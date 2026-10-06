(function () {
    var failures = [], calls = [], files = [], i;
    window.CameraApp = { action: function (name, argument) { calls.push([name, argument]); } };
    function check(condition, message) { if (!condition) failures.push(message); }
    STG.storageDenied(); STG.key('enter');
    check(calls.length === 0, 'denied storage must not start uploads');
    check(document.getElementById('library-count').textContent === 'STORAGE PERMISSION REQUIRED', 'storage denial guidance');
    for (i = 0; i < 29; i++) files.push({id:i,name:'DSC' + (1000+i) + (i % 3 ? '.JPG' : '.ARW'),size:12000000,synced:i % 4 === 0,today:i < 12});
    STG.library({files:files,raw:true,keepAlive:true,freeGb:12.4,wifi:true,battery:82,photoDate:"2026-10-06"});
    check(document.getElementById('sync-title').textContent === 'Sync Today (9)', 'sync today skips synced and older files');
    STG.key('enter'); check(calls[calls.length-1][1] === 'today', 'sync today action');
    STG.network({wifi:false}); check(document.getElementById('wifi').textContent === 'Wi-Fi OFF', 'live Wi-Fi status');
    STG.network({wifi:true});
    STG.key('right'); STG.key('enter');
    check(document.getElementById('gallery-grid').children.length === 12, 'gallery page limit');
    STG.key('enter'); check(document.getElementById('selection-count').textContent === '1 selected', 'toggle selection');
    STG.key('fn'); check(document.getElementById('selection-count').textContent === '21 selected', 'select all new');
    document.getElementById('start-upload').click();
    check(calls[calls.length-1][0] === 'upload' && JSON.parse(calls[calls.length-1][1]).length === 21, 'selected batch bridge');
    STG.key('filter'); check(document.getElementById('filter-label').textContent === 'NEW', 'filter shortcut');
    document.querySelector('[data-action="next"]').click();
    check(document.getElementById('gallery-grid').children.length === 9, 'partial final page');
    document.querySelector('[data-action="previous"]').click();
    STG.key('menu'); STG.key('down'); STG.key('enter');
    check(document.getElementById('screen-settings').className.indexOf('active') >= 0, 'settings navigation');
    STG.key('enter'); check(calls[calls.length-1][0] === 'raw', 'settings bridge');
    STG.progress({stage:'connecting',detail:'Connecting to Google Photos...',completed:0,total:21,filename:'',bytes:0,seconds:1});
    STG.key('menu'); check(calls[calls.length-1][0] === 'cancel', 'connection cancellation');
    STG.progress({stage:'uploading',detail:'50% · 1.20 MB/s',completed:1,total:21,fileProgress:50,filename:'DSC1001.JPG',bytes:12000000,seconds:8});
    check(Math.abs(parseFloat(document.getElementById('upload-progress-bar').style.width) - 1.5 / 21 * 100) < 0.01, 'accepted-byte progress includes the active file');
    check(document.getElementById('upload-filename').textContent === 'DSC1001.JPG', 'active filename');
    STG.progress({stage:'error',detail:'Connection failed',completed:1,total:21,filename:'',bytes:12000000,seconds:8});
    STG.key('enter');
    check(document.getElementById('screen-menu').className.indexOf('active') >= 0, 'error recovery');
    STG.library({files:[],raw:false,keepAlive:false,freeGb:0,wifi:false,battery:-1});
    STG.key('right'); STG.key('enter'); STG.key('down'); STG.key('fn');
    check(document.getElementById('empty-gallery').style.display === 'block', 'empty gallery');
    STG.key('menu');
    STG.library({files:files,raw:true,keepAlive:true,freeGb:12.4,wifi:true,battery:82,photoDate:"2026-10-06"});
    if (window.location.search.indexOf('gallery') >= 0) { STG.key('right'); STG.key('enter'); }
    if (window.location.search.indexOf('settings') >= 0) { STG.key('down'); STG.key('enter'); }
    if (window.location.search.indexOf('connecting') >= 0) STG.progress({stage:'connecting',detail:'Connecting to Google Photos...',completed:0,total:21,filename:'',bytes:0,seconds:1});
    if (window.location.search.indexOf('uploading') >= 0) STG.progress({stage:'uploading',detail:'Sending photo 2 of 21',completed:1,total:21,filename:'DSC1001.JPG',bytes:12000000,seconds:8});
    check(document.querySelectorAll('.screen.active .focused').length === 1, 'one active focus ring');
    STG.resize();
    var bounds = document.getElementById('app').getBoundingClientRect();
    check(bounds.left >= -1 && bounds.top >= -1 && bounds.right <= window.innerWidth + 1 && bounds.bottom <= window.innerHeight + 1, 'whole app fits actual viewport');
    check(Math.abs(bounds.height - window.innerHeight) <= 1 && Math.abs(bounds.width - window.innerWidth) <= 1, 'no letterboxing');
    var controls = document.querySelectorAll('.screen.active button'), rect;
    for (i = 0; i < controls.length; i++) {
        rect = controls[i].getBoundingClientRect();
        check(rect.left >= -1 && rect.top >= -1 && rect.right <= window.innerWidth + 1 && rect.bottom <= window.innerHeight + 1, 'every active control is visible');
    }
    check(document.documentElement.scrollWidth <= window.innerWidth, 'root horizontal overflow');
    check(document.documentElement.scrollHeight <= window.innerHeight, 'root vertical overflow');
    var result = document.createElement('meta'); result.name = 'test-result';
    result.content = failures.length ? failures.join('; ') : 'PASS'; document.head.appendChild(result);
}());
