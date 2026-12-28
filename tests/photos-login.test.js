/* Checks the sign-in page in a real browser. Google itself is never contacted. */
const { chromium } = require('../.tools/ui-browser/node_modules/playwright');
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const PAGE = 'https://nzzlinh.github.io/photos-login/', STATE = 'AbCdEfGh-_1';
const CHALLENGE = 'E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM';
const CODE = '4/0Test_' + 'aZ9-'.repeat(16);

(async function () {
    const browser = await chromium.launch({executablePath: process.env.BROWSER || '/opt/brave.com/brave/brave', headless: true, args: ['--no-sandbox']});
    try {
        const page = await browser.newPage({viewport: {width: 390, height: 780}, deviceScaleFactor: 2});
        const errors = [], out = path.resolve('.tools/ui-preview');
        fs.mkdirSync(out, {recursive: true});
        page.on('pageerror', error => errors.push(error.message));
        page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
        // Serves the local files at the registered address; everything else is blocked.
        await page.route('**/*', route => {
            const url = new URL(route.request().url());
            if (url.origin + '/photos-login/' !== PAGE) return route.abort();
            const file = path.resolve('web/photos-login', url.pathname.replace('/photos-login/', '') || 'index.html');
            return fs.existsSync(file) ? route.fulfill({path: file}) : route.fulfill({status: 204, body: ''});
        });
        const visible = () => page.$$eval('main > section', nodes => nodes.filter(n => !n.hidden).map(n => n.id).join());
        const open = async suffix => { await page.goto('about:blank'); await page.goto(PAGE + suffix); return visible(); };

        assert.strictEqual(await open('#' + CHALLENGE + '.' + STATE), 'start');
        const link = new URL(await page.getAttribute('#continue', 'href')), query = link.searchParams;
        assert.strictEqual(link.origin + link.pathname, 'https://accounts.google.com/o/oauth2/v2/auth');
        assert.strictEqual(query.get('redirect_uri'), PAGE);
        assert.strictEqual(query.get('code_challenge'), CHALLENGE);
        assert.strictEqual(query.get('code_challenge_method'), 'S256');
        assert.strictEqual(query.get('state'), STATE);
        assert.strictEqual(query.get('access_type'), 'offline');
        assert.strictEqual(query.get('scope'), 'https://www.googleapis.com/auth/photoslibrary.appendonly');
        await page.screenshot({path: path.join(out, 'login-start.png')});

        assert.strictEqual(await open('?' + new URLSearchParams({state: STATE, code: CODE, scope: 'x'})), 'code');
        assert.strictEqual(await page.locator('#qr svg').count(), 1);
        for (const [name, width, height] of [['code', 390, 780], ['code-small', 320, 568], ['code-wide', 780, 390]]) {
            await page.setViewportSize({width, height});
            const box = await page.locator('#qr svg').boundingBox();
            assert.ok(box.width >= Math.min(width, height) - 16 && box.y < 1 && box.y + box.height <= height + 1, name + ' fills the screen');
            await page.screenshot({path: path.join(out, 'login-' + name + '.png')});
        }
        await page.setViewportSize({width: 390, height: 780});

        assert.strictEqual(await open('?error=access_denied&state=' + STATE), 'problem');
        assert.strictEqual(await open('?code=x&state=%3Cscript%3E'), 'about');
        assert.strictEqual(await open('#wrong'), 'about');
        // Google requires a public home page that links to the same policy as the consent screen.
        assert.strictEqual(await open(''), 'about');
        await page.screenshot({path: path.join(out, 'login-home.png'), fullPage: true});
        for (const [file, heading] of [['privacy.html', 'Privacy policy'], ['terms.html', 'Terms of service']]) {
            await open('');
            await page.click('footer a[href="' + file + '"]');
            await page.waitForURL(PAGE + file);
            assert.strictEqual(await page.textContent('h1'), heading);
            assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), file + ' fits a phone');
            await page.screenshot({path: path.join(out, 'login-' + file.replace('html', 'png')), fullPage: true});
        }
        assert.deepStrictEqual(errors, []);
        console.log('Sign-in page checks passed');
    } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
