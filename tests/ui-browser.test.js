(function () {
    var failures = [], calls = [], files = [], i;
    window.thumbnailRequests = [];
    // Tests describe photos one by one; the app receives them packed as in MainActivity.publishLibrary.
    window.publish = function (data) {
        var names = [], flags = '', days = '', run = 0, j;
        for (j = 0; j < data.files.length; j++) {
            names.push(data.files[j].name);
            flags += (data.files[j].synced ? 1 : 0) + (data.files[j].today ? 2 : 0);
            run++;
            if (j + 1 < data.files.length && data.files[j + 1].day === data.files[j].day) continue;
            days += (days ? '/' : '') + (data.files[j].day || '') + '*' + run;
            run = 0;
        }
        STG.library({names:names.join('/'), flags:flags, days:days, photoDate:data.photoDate});
        STG.device(data);
    };
    window.CameraApp = { action: function (name, argument) {
        calls.push([name, argument]);
        if (name === 'thumbnails') {
            var request = JSON.parse(argument);
            window.thumbnailRequests.push(request);
            // Fixture image only: exercise actual decoding, not camera data.
            setTimeout(function () {
                [request.ids, request.ahead || []].forEach(function (ids) {
                    for (var j = 0, row; j < ids.length; j += 6) {
                        row = ids.slice(j, j + 6).map(function (id) { return {id:id, url:window.TEST_THUMBNAIL}; });
                        STG.thumbnails({request:request.request, items:row});
                    }
                });
            }, 20);
        }
    } };
    function check(condition, message) { if (!condition) failures.push(message); }
    function checkCursor(message) {
        var node = document.querySelector('.screen.active button.focused');
        var style = node && window.getComputedStyle(node, null);
        check(style && style.borderTopStyle === 'solid' && parseFloat(style.borderTopWidth) >= 1
            && style.borderTopColor === 'rgb(255, 255, 255)', message);
    }
    function checkHomeFill() {
        var buttons = document.querySelectorAll('.home-actions button'), j;
        for (j = 0; j < buttons.length; j++) check(
            (window.getComputedStyle(buttons[j], null).backgroundColor === 'rgb(255, 138, 43)') === (buttons[j].className.indexOf('focused') >= 0),
            'orange Home fill follows only the focused button');
    }
    function checkPhotoOrder(expected, message) {
        var photos = document.querySelectorAll('.photo'), ids = [], j;
        for (j = 0; j < photos.length; j++) ids.push(Number(photos[j].getAttribute('data-id')));
        check(JSON.stringify(ids) === JSON.stringify(expected), message);
    }
    function checkGalleryFooter() {
        var bar = document.querySelector('.gallery-footer'), bounds = bar.getBoundingClientRect();
        var nodes = bar.querySelectorAll('button, #page-label'), j, rect;
        for (j = 0; j < nodes.length; j++) {
            rect = nodes[j].getBoundingClientRect();
            check(rect.left >= bounds.left && rect.right <= bounds.right && rect.top >= bounds.top && rect.bottom <= bounds.bottom,
                'every footer component fits inside the navigation bar');
        }
        var buttons = bar.getElementsByTagName('button'), range = document.createRange();
        for (j = 0; j < buttons.length; j++) {
            range.selectNodeContents(buttons[j]);
            rect = range.getBoundingClientRect();
            var buttonBounds = buttons[j].getBoundingClientRect();
            check(rect.left >= buttonBounds.left && rect.right <= buttonBounds.right, 'footer button labels remain fully visible');
        }
        var slots = [bar.querySelector('[data-action="menu"]'), document.getElementById('tick-day'), document.getElementById('ticks'),
            document.getElementById('next-day'), document.getElementById('page-hint')];
        for (j = 1; j < slots.length; j++)
            check(slots[j - 1].getBoundingClientRect().right <= slots[j].getBoundingClientRect().left + 1, 'footer groups never overlap');
        var label = document.getElementById('page-label'), oldLabel = label.textContent;
        label.textContent = '167/167';
        var hint = document.getElementById('page-hint');
        check(hint.scrollWidth <= hint.clientWidth, 'large-card page count fits its slot');
        label.textContent = oldLabel;
    }
    function visibleActions() {
        var buttons = document.querySelectorAll('.home-actions button'), ids = [], j;
        for (j = 0; j < buttons.length; j++) if (buttons[j].style.display !== 'none') ids.push(buttons[j].id);
        return ids.join(',');
    }
    check(calls.length === 0, 'opening the app must not start a scan');
    check(visibleActions() === 'nav-scan,nav-settings', 'Home offers scanning before anything that needs photos');
    STG.key('enter'); check(calls.length === 1 && calls[0][0] === 'scan', 'OK starts scanning');
    STG.scanning({detail:'Finding photos…'});
    check(visibleActions() === 'nav-scan' && document.getElementById('nav-scan').textContent === 'Stop scanning', 'a running scan can only be stopped');
    check(document.getElementById('menu-exit').textContent === 'Stop', 'the key hint follows the running scan');
    STG.scanning({detail:'3226 photos found'});
    check(document.getElementById('backup-count').textContent === '3226 photos found', 'scan progress is shown');
    STG.key('enter'); check(calls[calls.length-1][0] === 'stopScan', 'OK stops the scan');
    STG.key('menu'); check(calls.length === 3 && calls[2][0] === 'stopScan', 'MENU stops the scan instead of leaving');
    STG.unscanned();
    check(visibleActions() === 'nav-scan,nav-settings', 'a stopped scan can be started again');
    calls.length = 0;
    STG.device({freeGb:1,wifi:false,battery:50,signedIn:false});
    check(visibleActions() === 'nav-signin,nav-scan,nav-settings', 'signing in comes first without a saved sign-in');
    STG.key('enter'); check(calls.length === 1 && calls[0][0] === 'signin', 'OK opens the phone sign-in');
    check(document.getElementById('account-state').textContent === 'Sign in ›', 'settings shows the missing sign-in');
    STG.device({freeGb:1,wifi:false,battery:50,signedIn:true});
    check(visibleActions() === 'nav-scan,nav-settings', 'the sign-in action disappears once signed in');
    calls.length = 0;
    STG.storageDenied();
    check(document.getElementById('library-count').textContent === 'STORAGE PERMISSION REQUIRED', 'storage denial guidance');
    for (i = 0; i < 29; i++) files.push({id:i,name:'DSC' + (1000+i) + (i % 3 ? '.JPG' : '.ARW'),size:12000000,synced:i % 4 === 0,today:i < 12,
        day:i < 12 ? '2026-10-06' : i < 20 ? '2026-10-07' : '2026-10-08'});
    window.publish({files:files,raw:true,keepAlive:true,freeGb:12.4,wifi:true,battery:82,photoDate:"2026-10-06"});
    check(document.getElementById('sync-title').textContent === 'Upload 9 photos', 'sync today skips synced and older files');
    check(document.getElementById('backup-count').textContent === '8 of 29 backed up', 'home summary uses upload history');
    check(visibleActions() === 'sync-today,nav-gallery,nav-scan,nav-settings', 'uploading and rescanning follow a scan');
    STG.key('enter'); check(calls[calls.length-1][1] === 'today', 'sync today action');
    STG.network({wifi:false}); check(document.getElementById('wifi').textContent === 'Wi-Fi OFF', 'live Wi-Fi status');
    STG.network({wifi:true});
    checkCursor('primary Home action has a visible cursor border');
    checkHomeFill();
    STG.dial('page', -1);
    check(document.querySelector('#screen-menu .focused').id === 'nav-settings', 'home top dial wraps backwards');
    checkHomeFill();
    STG.dial('wheel', 1);
    check(document.querySelector('#screen-menu .focused').id === 'sync-today', 'home wheel wraps forwards');
    checkHomeFill();
    STG.dial('page', 1);
    check(document.querySelector('#screen-menu .focused').id === 'nav-gallery', 'home top dial advances');
    checkCursor('Home cursor border follows dial navigation');
    checkHomeFill();
    STG.dial('wheel', -1);
    STG.key('right'); STG.key('enter');
    check(document.getElementById('gallery-grid').children.length === 18, 'gallery six-column page limit');
    check(document.querySelectorAll('.photo.synced').length === 0, 'uploaded photos hidden by default');
    checkPhotoOrder([27,26,25,23,22,21,19,18,17,15,14,13,11,10,9,7,6,5], 'new photos reverse across the whole first page');
    check(document.querySelector('.photo strong').textContent === '1027 RAW' && document.querySelectorAll('.photo strong')[1].textContent === '1026', 'tiles show the number and mark RAW files');
    checkGalleryFooter();
    checkCursor('unselected photo has a visible cursor border');
    var keptTile = document.querySelector('.photo'), requestsBefore = window.thumbnailRequests.length;
    STG.key('enter'); check(document.getElementById('selection-count').textContent === '1 selected', 'toggle selection');
    STG.key('enter'); check(document.getElementById('selection-count').textContent === '0 selected' && !document.querySelector('.photo.selected'), 'toggle selection off');
    STG.key('enter');
    check(document.querySelector('.photo') === keptTile && window.thumbnailRequests.length === requestsBefore, 'ticking a photo keeps the page and its thumbnails');
    check(document.querySelector('.photo.selected').getAttribute('data-id') === '27', 'reverse display preserves selected photo identity');
    checkCursor('selected photo keeps the white cursor border');
    var marker = document.querySelector('.photo.focused .marker'), tick = window.getComputedStyle(marker, ':after');
    check(marker.textContent === '' && tick.content !== 'none' && tick.borderRightStyle === 'solid' && tick.borderBottomStyle === 'solid'
        && tick.borderRightColor === 'rgb(31, 12, 0)' && parseFloat(tick.height) > 0, 'selection uses a drawn checkmark without a font glyph');
    STG.key('right');
    check(window.getComputedStyle(document.querySelector('.photo.selected'), null).borderTopColor === 'rgb(255, 138, 43)', 'selected photo returns to orange when cursor moves');
    checkCursor('photo cursor border follows directional navigation');
    STG.key('left');
    check(document.getElementById('gallery-title').textContent === '8 Oct 2026', 'the heading shows the day of the photo under the cursor');
    STG.key('fn'); check(document.getElementById('selection-count').textContent === '6 selected' && document.querySelectorAll('.photo.selected').length === 6, 'Fn completes the ticks of the day');
    STG.key('fn'); check(document.getElementById('selection-count').textContent === '0 selected', 'Fn again takes them away');
    STG.key('day'); check(document.querySelector('.photo.focused').getAttribute('data-id') === '19'
        && document.getElementById('gallery-title').textContent === '7 Oct 2026', 'PLAY jumps to the next day');
    STG.key('day'); check(document.querySelector('.photo.focused').getAttribute('data-id') === '11', 'and to the one after');
    STG.key('day'); check(document.querySelector('.photo.focused').getAttribute('data-id') === '27', 'the oldest day leads back to the newest');
    STG.dial('wheel', 1); check(document.querySelector('.photo.focused').getAttribute('data-id') === '26', 'the wheel moves photo by photo');
    STG.dial('wheel', -1); STG.dial('wheel', -1);
    check(document.querySelector('.photo.focused').getAttribute('data-id') === '27', 'the wheel stops at the newest photo');
    STG.key('ticks'); check(document.getElementById('selection-count').textContent === '21 selected' && document.getElementById('ticks-label').textContent === 'Clear', 'C2 ticks all new photos');
    STG.key('ticks'); check(document.getElementById('selection-count').textContent === '0 selected' && document.getElementById('ticks-label').textContent === 'All new'
        && !document.querySelector('.photo.selected'), 'C2 clears existing ticks');
    STG.key('ticks');
    document.dispatchEvent(new KeyboardEvent('keydown', {keyCode:67, bubbles:true}));
    check(calls[calls.length-1][0] === 'upload' && JSON.parse(calls[calls.length-1][1]).length === 21, 'selected batch bridge');
    check(document.getElementById('start-upload').textContent.indexOf('C1: Upload') >= 0, 'C1 upload label');
    STG.dial('page', 1); check(document.getElementById('page-label').textContent === '2/2', 'top dial changes gallery page');
    check(document.getElementById('gallery-grid').children.length === 3, 'page dial shows final new-photo page');
    checkPhotoOrder([3,2,1], 'new photos continue in reverse order on the last page');
    check(document.querySelector('.photo.focused').getAttribute('data-id') === '3', 'the page dial keeps the place on the page');
    STG.dial('wheel', 1); STG.dial('wheel', 1); STG.dial('wheel', 1); STG.key('down');
    check(document.querySelector('.photo.focused').getAttribute('data-id') === '1' && document.querySelectorAll('#screen-gallery .focused').length === 1, 'the cursor stays on the last photo');
    STG.key('left'); STG.key('left'); STG.dial('wheel', -1);
    check(document.getElementById('page-label').textContent === '1/2' && document.querySelector('.photo.focused').getAttribute('data-id') === '5', 'the wheel runs back into the previous page');
    STG.dial('wheel', 1);
    check(document.getElementById('page-label').textContent === '2/2' && document.querySelector('.photo.focused').getAttribute('data-id') === '3', 'and on into the next one');
    checkCursor('the cursor border is visible after changing the page');
    checkGalleryFooter();
    STG.dial('page', -1);
    STG.key('down');
    check(document.querySelector('.photo.focused') === document.getElementById('gallery-grid').children[6], 'down advances one six-column row');
    STG.key('filter'); check(document.getElementById('filter-label').textContent === 'ALL', 'filter shortcut');
    check(document.querySelector('.photo.focused').getAttribute('data-id') === '19', 'changing the filter stays at the same photo');
    checkPhotoOrder([28,27,26,25,24,23,22,21,20,19,18,17,16,15,14,13,12,11], 'all photos use the same reverse display order');
    STG.dial('page', 1);
    check(document.getElementById('gallery-grid').children.length === 11, 'all-photo page');
    checkPhotoOrder([10,9,8,7,6,5,4,3,2,1,0], 'all-photo reverse order continues across pages');
    STG.key('menu'); STG.key('down'); STG.key('enter');
    check(document.getElementById('page-label').textContent === '2/2', 'coming back to the gallery keeps the place');
    STG.dial('page', -1);
    STG.key('menu'); STG.key('down'); STG.key('down'); STG.key('down'); STG.key('enter');
    check(document.getElementById('screen-settings').className.indexOf('active') >= 0, 'settings navigation');
    STG.dial('wheel', 1);
    check(document.querySelector('#screen-settings .focused').getAttribute('data-action') === 'keepAlive', 'settings dial advances');
    STG.dial('page', -1);
    STG.key('enter'); check(calls[calls.length-1][0] === 'raw', 'settings bridge');
    STG.progress({stage:'connecting',detail:'Connecting to Google Photos...',completed:0,total:21,filename:'',bytes:0,seconds:1});
    check(document.getElementById('connecting-icon').textContent.trim() === '', 'connecting icon has no unsupported font glyph');
    check(window.getComputedStyle(document.querySelector('.connection-arrow'), ':before').borderBottomColor === 'rgb(255, 138, 43)', 'connecting arrow is drawn in orange');
    STG.key('menu'); check(calls[calls.length-1][0] === 'cancel', 'connection cancellation');
    STG.progress({stage:'uploading',detail:'50% · 1.20 MB/s',completed:1,total:21,fileProgress:50,filename:'DSC1001.JPG',bytes:12000000,seconds:8});
    check(Math.abs(parseFloat(document.getElementById('upload-progress-bar').style.width) - 1.5 / 21 * 100) < 0.01, 'accepted-byte progress includes the active file');
    check(document.getElementById('upload-filename').textContent === 'DSC1001.JPG', 'active filename');
    check(document.querySelectorAll('#upload-segments .complete').length === 1, 'confirmed photo highlights a segment');
    var keptSegment = document.getElementById('upload-segments').firstChild, keptName = document.getElementById('upload-filename').firstChild;
    STG.progress({stage:'uploading',detail:'60% · 1.20 MB/s',completed:1,total:21,fileProgress:60,filename:'DSC1001.JPG',bytes:12000000,seconds:9});
    check(document.getElementById('upload-segments').firstChild === keptSegment && document.getElementById('upload-filename').firstChild === keptName
        && document.getElementById('upload-status-text').textContent === '1 saved · 60% · 1.20 MB/s', 'progress repaints only what changed');
    STG.progress({stage:'uploading',detail:'Queued for media confirmation',completed:0,transferred:9,total:21,fileProgress:0,filename:'DSC1009.JPG',bytes:0,seconds:8});
    check(document.querySelectorAll('#upload-segments .complete').length === 9, 'sent photos highlight before batch confirmation');
    check(document.getElementById('upload-count-detail').textContent === '9 of 21 sent', 'sent count includes queued files');
    check(document.getElementById('upload-status-text').textContent.indexOf('0 saved') === 0, 'saved count remains honest before confirmation');
    check(Math.abs(parseFloat(document.getElementById('upload-progress-bar').style.width) - 9 / 21 * 100) < 0.01, 'transfer completion does not reset whole-batch progress');
    STG.progress({stage:'uploading',detail:'Confirming photos',completed:0,transferred:120,total:120,fileProgress:0,filename:'DSC1120.JPG',bytes:0,seconds:8});
    check(document.querySelectorAll('#upload-segments span').length === 30 && document.querySelectorAll('#upload-segments .complete').length === 30,
        'large batches keep a bounded strip and highlight all transferred files');
    check(document.querySelectorAll('#upload-segments .current').length === 0, 'all-sent batches have no unfinished current segment');
    STG.progress({stage:'error',detail:'Connection failed',completed:1,total:21,filename:'',bytes:12000000,seconds:8});
    check(document.getElementById('screen-result').className.indexOf('active') >= 0, 'separate error screen');
    check(document.getElementById('result-title').textContent === '1 of 21 photos saved', 'a partly failed upload says what was saved');
    STG.key('enter');
    check(document.getElementById('screen-menu').className.indexOf('active') >= 0, 'error recovery');
    STG.progress({stage:'error',detail:'Wi-Fi disconnected',completed:10,transferred:12,total:21,retryAvailable:true,filename:'',bytes:12000000,seconds:8});
    check(document.getElementById('result-network').textContent === 'Reconnect & retry', 'recoverable failure offers one reconnect and retry action');
    check(document.querySelector('#screen-result .focused').id === 'result-network', 'retry is focused on recoverable failure');
    STG.key('enter'); check(calls[calls.length-1][0] === 'retryUpload', 'OK retries the retained interrupted batch');
    STG.progress({stage:'connecting',detail:'Reconnecting Wi-Fi...',completed:10,transferred:12,total:21,filename:'',bytes:12000000,seconds:1});
    var beforeRetryEnter = calls.length;
    STG.key('enter');
    check(calls.length === beforeRetryEnter + 1 && calls[calls.length-1][0] === 'cancel', 'retry leaves the failed screen and cannot restart again');
    STG.progress({stage:'uploading',detail:'Resuming photo',completed:10,transferred:12,total:21,fileProgress:50,filename:'DSC1013.JPG',bytes:12000000,seconds:2});
    check(document.getElementById('upload-count-detail').textContent === '12 of 21 sent'
        && document.getElementById('upload-status-text').textContent.indexOf('10 saved') === 0, 'retry preserves saved and queued progress');
    STG.progress({stage:'error',detail:'Saving response was not confirmed',completed:10,total:21,retryAvailable:false,filename:'',bytes:12000000,seconds:2});
    check(document.getElementById('result-network').getAttribute('data-action') === 'wifi', 'uncertain media creation cannot replay the batch');
    STG.progress({stage:'error',detail:'Sign-in expired or revoked. Sign in again.',completed:0,total:21,retryAvailable:true,signIn:true,filename:'',bytes:0,seconds:2});
    check(document.querySelector('#screen-result .focused').getAttribute('data-action') === 'signin', 'a rejected sign-in leads straight to signing in');
    STG.key('menu');
    window.publish({files:[],raw:false,keepAlive:false,freeGb:0,wifi:false,battery:-1});
    check(visibleActions() === 'nav-scan,nav-settings' && document.getElementById('home-note').textContent === 'No photos on this card', 'an empty card offers nothing to upload');
    window.publish({files:[{name:'DSC1.JPG',synced:true,today:true}],photoDate:'2026-10-06',freeGb:1,battery:9});
    check(visibleActions() === 'nav-gallery,nav-scan,nav-settings' && document.getElementById('home-note').textContent === 'Every photo is backed up', 'a backed-up card does not offer an empty upload');
    STG.key('enter');
    if (document.getElementById('filter-label').textContent === 'ALL') STG.key('filter');
    check(document.getElementById('empty-gallery').style.display === 'block', 'empty gallery');
    STG.key('menu');
    window.publish({files:files,raw:true,keepAlive:true,freeGb:12.4,wifi:true,battery:82,photoDate:"2026-10-06"});
    if (window.location.search.indexOf('gallery') >= 0) { STG.key('right'); STG.key('enter'); }
    if (window.location.search.indexOf('settings') >= 0) { STG.key('down'); STG.key('down'); STG.key('down'); STG.key('enter'); }
    if (window.location.search.indexOf('start') >= 0) STG.unscanned();
    if (window.location.search.indexOf('signin') >= 0) { STG.unscanned(); STG.device({freeGb:1,wifi:true,battery:50,signedIn:false}); }
    if (window.location.search.indexOf('signedout') >= 0) STG.device({freeGb:1,wifi:true,battery:50,signedIn:false});
    if (window.location.search.indexOf('scanning') >= 0) STG.scanning({detail:'Checking photo database… 1251'});
    if (window.location.search.indexOf('connecting') >= 0) STG.progress({stage:'connecting',detail:'Connecting to Google Photos...',completed:0,total:21,filename:'',bytes:0,seconds:1});
    if (window.location.search.indexOf('uploading') >= 0) STG.progress({stage:'uploading',detail:'Sending photo 7 of 21',completed:0,transferred:6,total:21,fileProgress:50,filename:'DSC1007.JPG',photoId:7,bytes:12000000,seconds:8});
    if (window.location.search.indexOf('done') >= 0) STG.progress({stage:'done',detail:'Complete',completed:21,total:21,filename:'',bytes:12000000,seconds:8});
    if (window.location.search.indexOf('error') >= 0) STG.progress({stage:'error',detail:'Wi-Fi disconnected. Reconnect to continue the remaining photos.',completed:1,total:21,retryAvailable:true,filename:'',bytes:12000000,seconds:8});
    check(document.querySelectorAll('.screen.active .focused').length === 1, 'one active focus ring');
    checkCursor('active screen uses a visible cursor border');
    STG.resize();
    if (document.getElementById('screen-gallery').className.indexOf('active') >= 0) checkGalleryFooter();
    var names = document.querySelectorAll('.screen.active .photo strong');
    for (i = 0; i < names.length; i++) check(names[i].scrollWidth <= names[i].clientWidth, 'photo numbers are never cut off');
    var bounds = document.getElementById('app').getBoundingClientRect();
    check(bounds.left >= -1 && bounds.top >= -1 && bounds.right <= window.innerWidth + 1 && bounds.bottom <= window.innerHeight + 1, 'whole app fits actual viewport');
    check(Math.abs(bounds.height - window.innerHeight) <= 1 && Math.abs(bounds.width - window.innerWidth) <= 1, 'no letterboxing');
    var screenBounds = document.querySelector('.screen.active').getBoundingClientRect();
    check(Math.abs(screenBounds.height - bounds.height) <= 1 && Math.abs(screenBounds.top) <= 1, 'screen fills canvas without vertical offset');
    var controls = document.querySelectorAll('.screen.active button'), rect;
    for (i = 0; i < controls.length; i++) {
        if (controls[i].style.display === 'none') continue;
        rect = controls[i].getBoundingClientRect();
        check(rect.left >= -1 && rect.top >= -1 && rect.right <= window.innerWidth + 1 && rect.bottom <= window.innerHeight + 1, 'every active control is visible');
    }
    check(document.documentElement.scrollWidth <= window.innerWidth, 'root horizontal overflow');
    check(document.documentElement.scrollHeight <= window.innerHeight, 'root vertical overflow');
    var cards = document.querySelectorAll('.screen.active .photo');
    for (i = 0; i < cards.length; i++) {
        rect = cards[i].getBoundingClientRect();
        var gridRect = document.getElementById('gallery-grid').getBoundingClientRect();
        check(rect.bottom <= gridRect.bottom + 1, 'photo rows fit inside gallery');
    }
    var segments = document.querySelectorAll('#screen-uploading.active #upload-segments span');
    for (i = 0; i < segments.length; i++) {
        rect = segments[i].getBoundingClientRect();
        var stripBounds = document.getElementById('upload-segments').getBoundingClientRect();
        check(rect.height > 0 && rect.width > 0 && rect.bottom <= stripBounds.bottom + 1 && rect.right <= stripBounds.right + 1, 'progress segments have visible dimensions inside the strip');
        if (segments[i].className === 'complete') check(window.getComputedStyle(segments[i], null).backgroundColor === 'rgb(255, 138, 43)', 'sent segment paints orange');
    }
    var result = document.createElement('meta'); result.name = 'test-result';
    result.content = failures.length ? failures.join('; ') : 'PASS'; document.head.appendChild(result);
}());
