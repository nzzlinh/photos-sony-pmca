/* Real viewport screenshots; wait for bundled fonts before capturing the UI. */
const { chromium } = require('../.tools/ui-browser/node_modules/playwright');
const path = require('path');
const fs = require('fs');

async function waitForThumbnails(page) {
    const count = await page.locator('.photo').count();
    if (count) await page.locator('.photo.has-thumbnail').nth(count - 1).waitFor({state:'attached', timeout:5000});
}

(async function () {
    const dir = path.resolve('.tools/ui-preview');
    // Emulate an unrecognized HTML5 container and stale Gingerbread DOM metrics.
    fs.writeFileSync(path.join(dir, 'legacy-index.html'), fs.readFileSync(path.join(dir, 'index.html'), 'utf8')
        .replace('<main id="main">', '<stg-main id="main">').replace('</main>', '</stg-main>')
        .replace('<link rel="stylesheet" href="ui.css">', '<link rel="stylesheet" href="ui.css"><link rel="stylesheet" href="legacy-no-shadow.css">')
        .replace('<script src="navigation.js">', '<script src="legacy-metrics.js"></script><script src="navigation.js">')
        .replace('<script src="fixture.js">', '<script src="legacy-native.js"></script><script src="fixture.js">'));
    fs.writeFileSync(path.join(dir, 'legacy-metrics.js'),
        'Object.defineProperty(document.documentElement,"clientHeight",{get:function(){return window.innerHeight/2;}});' +
        'HTMLElement.prototype.scrollIntoView=function(){throw new Error("Fixed camera canvas must not scroll on focus");};');
    fs.writeFileSync(path.join(dir, 'legacy-native.js'),
        'STG.resize(window.innerWidth,window.innerHeight); window.dispatchEvent(new Event("resize"));');
    fs.writeFileSync(path.join(dir, 'legacy-no-shadow.css'), '* { box-shadow: none !important; -webkit-box-shadow: none !important; }' +
        '.gallery-footer, .gallery-footer * { font-family: monospace !important; }');
    fs.writeFileSync(path.join(dir, 'thumbnail.js'), 'window.TEST_THUMBNAIL = "data:image/jpeg;base64,'
        + fs.readFileSync(path.resolve('tests/fixtures/thumbnail.jpg')).toString('base64') + '";');
    const browser = await chromium.launch({
        executablePath: process.env.BROWSER || '/opt/brave.com/brave/brave',
        headless: true,
        args: ['--no-sandbox']
    });
    try {
        for (const viewport of [{width:854,height:480}, {width:424,height:240}, {width:640,height:480}, {width:960,height:540}, {width:385,height:289}]) {
            for (const screen of ['menu','signin','signedout','start','scanning','gallery','settings','connecting','uploading','done','error']) {
                const legacy = viewport.width === 385;
                const name = (legacy ? 'legacy-' : viewport.width === 854 ? '' : viewport.width === 424 ? 'compact-' : viewport.width === 640 ? 'camera-' : 'pdf-') + screen;
                const page = await browser.newPage({viewport, deviceScaleFactor:1});
                const errors = [];
                page.on('pageerror', error => errors.push(error.message));
                await page.goto('file://' + dir + (legacy ? '/legacy-index.html?' : '/index.html?') + name);
                await page.evaluate(async () => { await document.fonts.ready; STG.resize(); });
                if (screen === 'gallery') {
                    await waitForThumbnails(page);
                    await page.evaluate(() => {
                        const previous = window.thumbnailRequests[window.thumbnailRequests.length - 1];
                        const displayed = Array.from(document.querySelectorAll('.photo')).map(n => Number(n.getAttribute('data-id')));
                        if (previous.ids.length > 18 || JSON.stringify(previous.ids) !== JSON.stringify(displayed)) throw new Error('thumbnail request exceeds visible page');
                        STG.dial('page', 1);
                        const tiles = Array.from(document.querySelectorAll('.photo')), tile = tiles[0];
                        if (JSON.stringify(previous.ahead) !== JSON.stringify(tiles.map(n => Number(n.getAttribute('data-id')))))
                            throw new Error('the following page was not requested ahead');
                        if (tiles.some(n => n.className.indexOf('has-thumbnail') < 0)) throw new Error('a page read ahead must show at once');
                        STG.thumbnails({request:previous.request,items:[{id:Number(tile.getAttribute('data-id')),url:window.TEST_THUMBNAIL + 'STALE'}]});
                        if (tile.style.backgroundImage.indexOf('STALE') >= 0) throw new Error('stale thumbnail response reached the new page');
                    });
                    await waitForThumbnails(page);
                    await page.evaluate(() => { STG.dial('page', -1); });
                    await waitForThumbnails(page);
                }
                if (screen === 'uploading') {
                    await page.locator('#upload-thumbnail.has-thumbnail').waitFor({state:'attached', timeout:5000});
                    await page.evaluate(() => {
                        const before = window.thumbnailRequests.length;
                        const data = {stage:'uploading',detail:'Sending photo 7 of 21',completed:0,transferred:6,total:21,fileProgress:60,filename:'DSC1007.JPG',photoId:7,bytes:12000000,seconds:8};
                        STG.progress(data);
                        if (window.thumbnailRequests.length !== before) throw new Error('same upload photo was requested twice');
                        STG.progress({...data,photoId:10,filename:'DSC1010.JPG'});
                        const current = window.thumbnailRequests[window.thumbnailRequests.length - 1];
                        if (current.ids.length !== 1 || current.ids[0] !== 10) throw new Error('upload must request only its current photo');
                        if (document.querySelector('#upload-thumbnail.has-thumbnail')) throw new Error('previous upload thumbnail was not cleared');
                        STG.thumbnails({request:current.request,items:[{id:7,url:window.TEST_THUMBNAIL}]});
                        if (document.querySelector('#upload-thumbnail.has-thumbnail')) throw new Error('wrong upload photo was accepted');
                    });
                    await page.locator('#upload-thumbnail.has-thumbnail').waitFor({state:'attached', timeout:5000});
                    await page.evaluate(() => {
                        const before = window.thumbnailRequests.length;
                        STG.progress({stage:'uploading',detail:'Sending photo 7 of 21',completed:0,transferred:6,total:21,fileProgress:50,filename:'DSC1007.JPG',photoId:7,bytes:12000000,seconds:8});
                        if (window.thumbnailRequests.length !== before) throw new Error('upload did not reuse its cached preview');
                    });
                    await page.locator('#upload-thumbnail.has-thumbnail').waitFor({state:'attached', timeout:5000});
                }
                const fontsLoaded = await page.evaluate(() => document.fonts.check('600 24px Sora') && document.fonts.check('400 22px Figtree'));
                if (!fontsLoaded) throw new Error(name + ': bundled design fonts did not load');
                if (legacy && await page.locator('#main').evaluate(node => getComputedStyle(node).display) !== 'block')
                    throw new Error(name + ': legacy container must have explicit block layout');
                const result = await page.locator('meta[name="test-result"]').getAttribute('content');
                if (result !== 'PASS' || errors.length) throw new Error(name + ': ' + result + ' ' + errors.join('; '));
                await page.screenshot({path:path.join(dir, name + '.png')});
                if (name === 'camera-menu') {
                    await page.evaluate(() => STG.dial('page', 1));
                    await page.screenshot({path:path.join(dir, 'camera-menu-focus.png')});
                }
                fs.writeFileSync(path.join(dir, name + '-result.html'), await page.content());
                await page.close();
            }
        }
        // Repeatable design comparisons use the PDF's home counts and selected tiles.
        const page = await browser.newPage({viewport:{width:960,height:540}, deviceScaleFactor:1});
        await page.goto('file://' + dir + '/index.html?menu');
        await page.evaluate(async () => {
            await document.fonts.ready;
            const files = [];
            for (let i=0; i<142; i++) files.push({id:i,name:'DSC'+(3412+i)+'.JPG',synced:i>=24,today:i<24,day:i<24?'2026-10-06':'2026-10-05'});
            window.publish({files,raw:true,keepAlive:true,freeGb:12.4,wifi:true,battery:82,photoDate:'2026-10-06'});
            STG.resize();
        });
        await page.screenshot({path:path.join(dir,'reference-home.png')});
        await page.evaluate(() => {
            STG.key('down'); STG.key('enter');
            if (document.getElementById('filter-label').textContent === 'ALL') STG.key('filter');
            for (const id of [23,22,18,17,14,12]) document.querySelector('[data-id="'+id+'"]').click();
            document.querySelector('[data-id="17"]').click();
            document.querySelector('[data-id="17"]').click();
        });
        await waitForThumbnails(page);
        await page.screenshot({path:path.join(dir,'reference-gallery.png')});
        await page.evaluate(() => STG.progress({stage:'uploading',detail:'Sending photo 15 of 24',completed:14,total:24,fileProgress:88,filename:'DSC3426.JPG',photoId:14,bytes:14400000,seconds:6}));
        await page.locator('#upload-thumbnail.has-thumbnail').waitFor({state:'attached', timeout:5000});
        await page.screenshot({path:path.join(dir,'reference-uploading.png')});
        await page.evaluate(() => STG.progress({stage:'done',detail:'Complete',completed:24,total:24,filename:'',bytes:14400000,seconds:6}));
        await page.screenshot({path:path.join(dir,'reference-done.png')});
        await page.evaluate(() => STG.progress({stage:'error',detail:'Connect the camera to a network to upload. Your photos are safe on the card.',completed:0,total:24,filename:'',bytes:0,seconds:1}));
        await page.screenshot({path:path.join(dir,'reference-error.png')});
        await page.evaluate(() => { STG.key('menu'); STG.key('down'); STG.key('down'); STG.key('down'); STG.key('enter'); });
        await page.screenshot({path:path.join(dir,'reference-settings.png')});
        await page.close();
        console.log('UI workflow, control/grid bounds, and screenshots passed at 854×480, 424×240, 640×480, and 960×540, plus 385×289 with legacy DOM metrics; PDF comparison screenshots generated.');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
