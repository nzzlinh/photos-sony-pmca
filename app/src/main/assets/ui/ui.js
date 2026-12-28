/* Bundled ES5 UI: local fonts, no network requests or full-size image buffers. */
(function () {
    var files = [], selected = {}, onlyNew = true, page = 0, turned = 1, screen = 'menu';
    var focusIndex = 0, items = [], busy = false, terminal = false, noticeTimer = null;
    var viewport = null;
    var thumbnailRequest = 0, thumbnailTimer = null, thumbnails = {}, thumbnailOrder = [];
    var uploadPhotoId = -1;
    var columns = 6, pageSize = 18, gridCount = 0, cursor = 0, ready = false, scanning = false, photoDate = "";
    var listed = [], selectedCount = 0, newCount = 0, todayCount = 0, signedIn = true, segmentState = '';
    function el(id) { return document.getElementById(id); }
    /* Unchanged text is left alone: every repaint takes processor time from a running upload. */
    function text(id, value) {
        var node = el(id);
        value = value == null ? '' : String(value);
        if (node.textContent !== value) node.textContent = value;
    }
    function bridge(action, argument) {
        if (window.CameraApp) window.CameraApp.action(action, argument || '');
        else if (window.location.pathname.indexOf('/android_asset/') >= 0)
            window.location.href = 'stg://action?name=' + encodeURIComponent(action) + '&argument=' + encodeURIComponent(argument || '');
        else notify('Preview only. Camera actions run in the APK.');
    }
    function notify(message) {
        clearTimeout(noticeTimer); text('notice', message); el('notice').style.display = 'block';
        noticeTimer = setTimeout(function () { el('notice').style.display = 'none'; }, 4000);
    }
    function focus(index) {
        if (!items.length) return;
        if (items[focusIndex]) items[focusIndex].className = items[focusIndex].className.replace(/ focused/g, '');
        focusIndex = Math.max(0, Math.min(items.length - 1, index));
        items[focusIndex].className += ' focused'; items[focusIndex].focus();
        if (screen === 'gallery') { cursor = page * pageSize + focusIndex; text('gallery-title', dayTitle(listed[cursor].day)); }
        // All controls fit the fixed canvas; scrolling can move it on old WebViews.
    }
    /* In the gallery the cursor stays on the photos: every other control there has its own key. */
    function collect() {
        var buttons = el(screen === 'gallery' ? 'gallery-grid' : 'screen-' + screen).getElementsByTagName('button'), i;
        items = [];
        for (i = 0; i < buttons.length; i++) {
            buttons[i].className = buttons[i].className.replace(/ focused/g, '');
            if (buttons[i].style.display !== 'none') items.push(buttons[i]);
        }
        focusIndex = 0; focus(0);
    }
    function show(next) {
        if ((screen === 'gallery' || screen === 'uploading') && next !== screen) {
            thumbnailRequest++; clearTimeout(thumbnailTimer);
            bridge('cancelThumbnails');
        }
        if (next !== 'uploading') {
            uploadPhotoId = -1;
            el('upload-thumbnail').style.backgroundImage = '';
            el('upload-thumbnail').className = 'upload-thumb';
        }
        clearTimeout(noticeTimer); el('notice').style.display = 'none';
        el('screen-' + screen).className = el('screen-' + screen).className.replace(/ active/g, '');
        screen = next; el('screen-' + screen).className += ' active';
        if (screen === 'gallery') renderGallery(); else collect();
    }
    /* The number tells photos apart; a whole name does not fit. The footer shows it in full. */
    function shortName(name) {
        var parts = /(\d{4})\.(\w+)$/.exec(name);
        return parts ? parts[1] + (parts[2].toUpperCase() === 'JPG' ? '' : parts[2].toUpperCase() === 'ARW' ? ' RAW' : ' video') : name;
    }
    /* Newest first. Kept between pages: a full card has thousands of photos. */
    function list() {
        var i;
        listed = [];
        for (i = files.length - 1; i >= 0; i--) if (!onlyNew || !files[i].synced) listed.push(files[i]);
    }
    function dayTitle(day) {
        var parts = (day || '').split('-');
        return parts.length !== 3 ? 'No date' : Number(parts[2]) + ' ' + ['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'][parts[1] - 1] + ' ' + parts[0];
    }
    function mark(tile, file) {
        var chosen = !!selected[file.id];
        tile.className = tile.className.replace(/ selected/g, '') + (chosen ? ' selected' : '');
        tile.setAttribute('aria-pressed', chosen ? 'true' : 'false');
        tile.getElementsByTagName('span')[1].textContent = chosen ? '' : file.synced ? 'SYNCED' : 'NEW';
    }
    function showSelection() {
        text('selection-count', selectedCount + ' selected');
        text('upload-count', selectedCount);
        text('ticks-label', selectedCount ? 'Clear' : 'All new');
    }
    /* Shows the page that holds the cursor. */
    function renderGallery() {
        var pages = Math.max(1, Math.ceil(listed.length / pageSize));
        cursor = Math.max(0, Math.min(listed.length - 1, cursor));
        page = Math.floor(cursor / pageSize);
        var grid = el('gallery-grid'), i, file, tile, badge, marker, title, ids = [];
        var request = ++thumbnailRequest, ahead = [], following = (page + turned + pages) % pages;
        clearTimeout(thumbnailTimer);
        while (grid.firstChild) grid.removeChild(grid.firstChild);
        gridCount = Math.min(pageSize, Math.max(0, listed.length - page * pageSize));
        for (i = 0; i < gridCount; i++) {
            file = listed[page * pageSize + i]; tile = document.createElement('button');
            tile.className = 'photo palette-' + (file.id % 18) + (file.synced ? ' synced' : '');
            tile.setAttribute('data-action', 'photo'); tile.setAttribute('data-id', file.id);
            tile.setAttribute('data-filename', file.name); tile.setAttribute('aria-label', file.name + (file.synced ? ', uploaded' : ''));
            badge = document.createElement('span'); badge.className = 'badge';
            badge.textContent = file.name.substring(file.name.lastIndexOf('.') + 1).toUpperCase();
            marker = document.createElement('span'); marker.className = 'marker';
            title = document.createElement('strong'); title.textContent = shortName(file.name);
            tile.appendChild(badge); tile.appendChild(marker); tile.appendChild(title); mark(tile, file);
            if (thumbnails[file.id]) showThumbnail(tile, thumbnails[file.id]); else ids.push(file.id);
            grid.appendChild(tile);
        }
        showSelection();
        text('filter-label', onlyNew ? 'NEW' : 'ALL');
        el('filter-new').className = onlyNew ? 'active' : '';
        el('filter-all').className = onlyNew ? '' : 'active';
        text('gallery-total', onlyNew ? 'Uploaded photos are hidden' : files.length + ' photos on card');
        text('page-label', (page + 1) + '/' + pages);
        el('empty-gallery').style.display = gridCount ? 'none' : 'block';
        text('empty-gallery', onlyNew ? 'No new photos' : 'No photos');
        if (gridCount) { i = cursor % pageSize; collect(); if (i) focus(i); }
        else { items = []; focusIndex = 0; text('gallery-title', 'Choose photos'); }
        // The camera opens files slowly, so the page likely to come next is read while this one is viewed.
        if (following !== page) for (i = following * pageSize; i < Math.min(listed.length, (following + 1) * pageSize); i++)
            if (!thumbnails[listed[i].id]) ahead.push(listed[i].id);
        if ((ids.length || ahead.length) && ready) thumbnailTimer = setTimeout(function () {
            if (screen === 'gallery' && !busy && request === thumbnailRequest)
                bridge('thumbnails', JSON.stringify({request:request, ids:ids, ahead:ahead}));
        }, 100);
    }
    function go(index) {
        if (index < 0 || index === cursor) return;
        var target = Math.floor(index / pageSize);
        if (target === page) { focus(index % pageSize); return; }
        turned = index < cursor ? -1 : 1; cursor = index; renderGallery();
    }
    /* The cursor keeps its place on the page. The last page leads to the first and back. */
    function turn(direction) {
        var pages = Math.max(1, Math.ceil(listed.length / pageSize));
        turned = direction;
        cursor = Math.min(listed.length - 1, (page + direction + pages) % pages * pageSize + focusIndex);
        renderGallery();
    }
    /* Older photos follow, so the next day is the one before; after the oldest comes the newest. */
    function nextDay() {
        if (!listed.length) return;
        var day = listed[cursor].day, i = cursor;
        while (i < listed.length && (!listed[i].day || listed[i].day === day)) i++;
        go(i < listed.length ? i : 0);
    }
    /* Ticks every photo of the day that is not uploaded yet, or takes those ticks away. */
    function tickDay() {
        if (!listed.length) return;
        var day = listed[cursor].day, group = [], ticked = 0, i;
        for (i = 0; i < files.length; i++) if (files[i].day === day && !files[i].synced) {
            group.push(files[i].id);
            if (selected[files[i].id]) ticked++;
        }
        if (!group.length) return notify('This day is already uploaded.');
        for (i = 0; i < group.length; i++) if (ticked === group.length) delete selected[group[i]]; else selected[group[i]] = true;
        selectedCount += ticked === group.length ? -ticked : group.length - ticked;
        markPage();
    }
    function markPage() {
        var tiles = el('gallery-grid').getElementsByTagName('button'), i;
        for (i = 0; i < gridCount; i++) mark(tiles[i], listed[page * pageSize + i]);
        showSelection();
    }
    function showThumbnail(tile, url) {
        tile.style.backgroundImage = 'url("' + url + '")';
        if (tile.className.indexOf(' has-thumbnail') < 0) tile.className += ' has-thumbnail';
    }
    /* data: {request, items: [{id, url}]}, one gallery row of this page or the following one. */
    function receiveThumbnails(data) {
        if ((screen !== 'gallery' && screen !== 'uploading') || data.request !== thumbnailRequest) return;
        var tiles = el('gallery-grid').getElementsByTagName('button'), i, j, item, shown;
        for (i = 0; i < data.items.length; i++) {
            item = data.items[i];
            if (item.url.indexOf('data:image/jpeg;base64,') !== 0) continue;
            if (screen === 'uploading') {
                if (item.id !== uploadPhotoId) continue;
                rememberThumbnail(item);
                showThumbnail(el('upload-thumbnail'), item.url);
            } else {
                rememberThumbnail(item);
                for (j = 0; j < gridCount; j++) if (tiles[j].getAttribute('data-id') === String(item.id)) {
                    showThumbnail(tiles[j], item.url);
                    shown = item;
                }
            }
        }
        if (shown) {
            // Reports for LOG.TXT when the row has been decoded.
            var last = new Image();
            last.onload = function () { if (data.request === thumbnailRequest) bridge('thumbnailsShown'); };
            last.src = shown.url;
        }
    }
    /* Six pages, about 1 MB. */
    function rememberThumbnail(item) {
        if (!thumbnails[item.id]) thumbnailOrder.push(item.id);
        thumbnails[item.id] = item.url;
        if (thumbnailOrder.length > 108) delete thumbnails[thumbnailOrder.shift()];
    }
    function uploadThumbnail(data) {
        if (data.stage === 'stopping') return;
        var id = typeof data.photoId === 'number' ? data.photoId : -1;
        if (id === uploadPhotoId) return;
        uploadPhotoId = id;
        var request = ++thumbnailRequest, tile = el('upload-thumbnail');
        tile.style.backgroundImage = ''; tile.className = 'upload-thumb';
        if (id < 0) { bridge('cancelThumbnails'); return; }
        if (thumbnails[id]) {
            bridge('cancelThumbnails');
            showThumbnail(tile, thumbnails[id]);
        } else bridge('thumbnails', JSON.stringify({request:request, ids:[id]}));
    }
    function uploadSelected() {
        if (!ready) return;
        var ids = [], i;
        for (i = 0; i < files.length; i++) if (selected[files[i].id]) ids.push(files[i].id);
        if (!ids.length) return notify('Tick photos with [OK], or a whole day with [Fn].');
        bridge('upload', JSON.stringify(ids));
    }
    function action(name, node) {
        if (busy && name !== 'cancel') return;
        var i, id;
        if (name === 'quick') bridge('upload', 'today');
        else if (name === 'gallery') show('gallery');
        else if (name === 'settings') show('settings');
        else if (name === 'menu') show('menu');
        else if (name === 'photo') {
            // Only this photo changes; rebuilding the page also reloaded every thumbnail.
            id = Number(node.getAttribute('data-id'));
            if (selected[id]) { delete selected[id]; selectedCount--; } else { selected[id] = true; selectedCount++; }
            mark(node, files[id]);
            showSelection();
        }
        else if (name === 'ticks') {
            i = selectedCount; selected = {}; selectedCount = i ? 0 : newCount;
            if (!i) for (; i < files.length; i++) if (!files[i].synced) selected[i] = true;
            markPage();
        }
        else if (name === 'tick-day') tickDay();
        else if (name === 'day') nextDay();
        else if (name === 'filter') {
            // Stay at the same photo, or at the next older one when it is hidden now.
            id = listed.length ? listed[cursor].id : -1; onlyNew = !onlyNew; turned = 1; list();
            for (cursor = 0; cursor < listed.length && listed[cursor].id > id && id >= 0; cursor++) {}
            renderGallery();
        }
        else if (name === 'previous') { turn(-1); }
        else if (name === 'next') { turn(1); }
        else if (name === 'selected-upload') uploadSelected();
        else if (name === 'cancel') { if (terminal) show('menu'); else bridge('cancel'); }
        else bridge(name);
    }
    function key(name) {
        if (name === 'menu') { if (busy) bridge('cancel'); else if (scanning) bridge('stopScan'); else if (screen !== 'menu') show('menu'); else bridge('exit'); return; }
        if (screen === 'gallery') {
            if (name === 'fn') action('tick-day');
            else if (name === 'filter' || name === 'ticks' || name === 'day') action(name);
            else if (name === 'upload') action('selected-upload');
            else if (name === 'up' || name === 'down' || name === 'left' || name === 'right')
                go(STGNavigation.photo(cursor, name, listed.length, columns));
        }
        if (name === 'enter') { if (items[focusIndex]) action(items[focusIndex].getAttribute('data-action'), items[focusIndex]); return; }
        if (screen !== 'gallery' && (name === 'up' || name === 'down' || name === 'left' || name === 'right'))
            focus(STGNavigation.next(focusIndex, name, items.length));
    }
    /* 'page' is the dial on top, 'wheel' the one around OK. */
    function dial(name, direction) {
        if (busy || !direction) return;
        direction = direction < 0 ? -1 : 1;
        if (screen !== 'gallery') {
            key(direction > 0 ? 'down' : 'up');
            return;
        }
        if (name === 'page') turn(direction); else key(direction > 0 ? 'right' : 'left');
    }
    /* Home offers only what is possible: sign in and scan first, then upload. */
    function home() {
        el('nav-signin').style.display = signedIn || scanning ? 'none' : '';
        el('sync-today').style.display = ready && signedIn && todayCount ? '' : 'none';
        el('nav-gallery').style.display = ready && files.length ? '' : 'none';
        text('home-note', !signedIn ? 'Sign in once to start uploading' : !ready ? 'Google Photos · original size'
            : !files.length ? 'No photos on this card' : !newCount ? 'Every photo is backed up'
            : !photoDate ? 'Choose the photos to upload' : (todayCount ? 'Latest day: ' : 'Backed up: ') + photoDate);
        el('nav-settings').style.display = scanning ? 'none' : '';
        text('nav-scan', scanning ? 'Stop scanning' : ready ? 'Scan again' : 'Start scanning');
        el('nav-scan').setAttribute('data-action', scanning ? 'stopScan' : 'scan');
        text('menu-exit', scanning ? 'Stop' : 'Exit');
        el('screen-menu').className = el('screen-menu').className.replace(/ scanned/g, '') + (ready ? ' scanned' : '');
        if (screen === 'menu') collect();
    }
    function forget(message) {
        files = []; listed = []; selected = {}; selectedCount = newCount = todayCount = 0;
        thumbnails = {}; thumbnailOrder = []; ready = false; photoDate = '';
        text('sync-count', '—'); text('backup-count', message); text('library-count', message);
        ring(0);
    }
    function ring(part) {
        var ctx = el('backup-ring').getContext('2d');
        if (!ctx) return;
        ctx.clearRect(0, 0, 176, 176); ctx.lineWidth = 13; ctx.lineCap = 'round';
        ctx.beginPath(); ctx.strokeStyle = 'rgba(255,255,255,.22)'; ctx.arc(88, 88, 77, 0, Math.PI * 2, false); ctx.stroke();
        if (!part) return;
        ctx.beginPath(); ctx.strokeStyle = '#ff8a2b';
        ctx.arc(88, 88, 77, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * part, false); ctx.stroke();
    }
    function scanProgress(data) {
        if (!scanning) {
            scanning = true; forget(data.detail);
            if (screen !== 'menu') show('menu');
            home();
        } else text('backup-count', data.detail);
    }
    function unscanned() { scanning = false; forget('Card not scanned'); home(); }
    function library(data) {
        var i, flag, names = data.names ? data.names.split('/') : [], runs = (data.days || '').split('/'), run = ['', 0], left = 0;
        cursor = 0; files = []; selected = {}; selectedCount = newCount = todayCount = 0;
        thumbnails = {}; thumbnailOrder = []; ready = true; scanning = false;
        photoDate = data.photoDate || '';
        for (i = 0; i < names.length; i++) {
            flag = data.flags.charCodeAt(i) - 48;
            while (!left && runs.length) { run = runs.shift().split('*'); left = Number(run[1]) || 0; }
            if (left) left--; else run = [''];
            files.push({id:i, name:names[i], synced:(flag & 1) !== 0, day:run[0]});
            if (flag & 1) continue;
            newCount++;
            if (flag & 2) todayCount++;
        }
        list();
        text('sync-count', todayCount);
        text('backup-count', (files.length - newCount) + ' of ' + files.length + ' backed up');
        text('sync-title', 'Upload ' + todayCount + (todayCount === 1 ? ' photo' : ' photos'));
        ring(files.length ? (files.length - newCount) / files.length : 0);
        text('photo-date', photoDate ? 'Photo date ' + photoDate : 'Photo date —');
        text('library-count', files.length + ' photos · ' + newCount + ' new');
        home();
        if (screen === 'gallery') renderGallery();
    }
    function device(data) {
        var oldIndex = focusIndex;
        text('storage', 'SD ' + Number(data.freeGb).toFixed(1) + ' GB');
        text('wifi', data.wifi ? 'Wi-Fi ON' : 'Wi-Fi OFF');
        text('battery', data.battery >= 0 ? data.battery + '%' : '—');
        text('raw-state', data.raw ? 'ON' : 'OFF'); text('keepalive-state', data.keepAlive ? 'ON' : 'OFF');
        el('raw-state').className = 'toggle' + (data.raw ? '' : ' off');
        el('keepalive-state').className = 'toggle' + (data.keepAlive ? '' : ' off');
        text('account-state', data.signedIn === false ? 'Sign in ›' : 'Signed in ›');
        if (signedIn !== (data.signedIn !== false)) { signedIn = !signedIn; home(); }
        if (screen === 'settings') focus(oldIndex);
    }
    function progress(data) {
        var connecting = data.stage === 'connecting', stopping = data.stage === 'stopping';
        terminal = data.stage === 'done' || data.stage === 'error'; busy = !terminal;
        var error = data.stage === 'error';
        if (terminal) {
            text('result-icon', error ? '!' : data.completed === data.total ? '✓' : '—');
            text('result-title', error ? data.signIn ? 'Sign in to continue' : data.completed ? data.completed + ' of ' + data.total + ' photos saved' : 'Upload failed' : data.completed === data.total ? data.completed + ' photos backed up' : 'Upload stopped');
            text('result-detail', error ? data.detail : data.completed + ' of ' + data.total + ' photos saved to Google Photos');
            text('result-done', error ? 'Back' : 'Done');
            el('result-panel').className = 'panel result-panel' + (error ? ' error' : '');
            el('result-network').style.display = error ? 'inline-block' : 'none';
            var next = data.signIn || data.retryAvailable;
            el('result-network').setAttribute('data-action', data.signIn ? 'signin' : next ? 'retryUpload' : 'wifi');
            el('result-network').className = next ? 'primary' : '';
            text('result-network', data.signIn ? 'Sign in with phone' : next ? 'Reconnect & retry' : 'Choose network');
            el('result-done').className = error && next ? '' : 'primary';
            text('result-ok-help', error ? data.signIn ? 'Sign in' : next ? 'Retry' : 'Back' : 'Done');
        }
        var nextScreen = terminal ? 'result' : connecting ? 'connecting' : 'uploading';
        if (screen !== nextScreen) show(nextScreen);
        if (error && (data.signIn || data.retryAvailable)) focus(1);
        if (connecting) {
            text('connecting-status-detail', data.detail);
            el('connecting-progress-bar').style.width = data.detail.indexOf('Google') >= 0 ? '65%' : '20%';
        } else if (!terminal) {
            uploadThumbnail(data);
            var sent = Math.max(data.completed, typeof data.transferred === 'number' ? data.transferred : data.completed);
            var accepted = Math.min(data.total, sent + (data.fileProgress || 0) / 100);
            var percent = data.total ? accepted / data.total * 100 : 0;
            text('upload-title', data.stage === 'error' ? 'Upload failed' : terminal ? 'Complete' : stopping ? 'Stopping' : 'Uploading');
            text('upload-filename', data.filename || (terminal ? data.completed + ' / ' + data.total : 'Current request'));
            text('upload-percent', Math.round(percent) + '%');
            text('upload-count-detail', sent + ' of ' + data.total + ' sent');
            text('upload-status-text', data.completed + ' saved · ' + data.detail);
            var speed = /([0-9.]+)\s*MB\/s/.exec(data.detail);
            text('upload-speed', speed ? speed[1] + ' MB/s' : data.bytes && data.seconds ? (data.bytes / data.seconds / 1000000).toFixed(2) + ' MB/s' : '— MB/s');
            el('upload-progress-bar').style.width = percent + '%';
            var segments = el('upload-segments'), count = Math.min(30, data.total), j, segment;
            var finished = data.total ? Math.floor(sent / data.total * count) : 0;
            segments.setAttribute('aria-label', sent + ' of ' + data.total + ' sent; ' + data.completed + ' saved');
            var state = [count, finished, sent < data.total].join();
            if (state !== segmentState) while (segments.firstChild) segments.removeChild(segments.firstChild);
            for (j = 0; state !== segmentState && j < count; j++) {
                segment = document.createElement('span');
                segment.className = j < finished ? 'complete' : j === finished && sent < data.total ? 'current' : '';
                segment.style.width = (100 / count - .5) + '%';
                segments.appendChild(segment);
            }
            segmentState = state;
            el('upload-control').setAttribute('data-action', terminal ? 'menu' : 'cancel');
            text('upload-control', terminal ? 'OK: Menu' : stopping ? 'Stopping…' : 'Menu: Stop');
        }
    }
    function resize(width, height) {
        // Native measurements avoid Gingerbread's stale document viewport height.
        if (width > 0 && height > 0) viewport = {width:width, height:height};
        width = viewport ? viewport.width : document.documentElement.clientWidth || window.innerWidth;
        height = viewport ? viewport.height : document.documentElement.clientHeight || window.innerHeight;
        if (!width || !height) return;
        var scale = width / 640, app = el('app');
        // Preserve width scaling and let the layout fill the camera's actual aspect ratio.
        app.style.zoom = scale;
        app.style.height = (height / scale) + 'px';
        el('main').style.height = (height / scale) + 'px';
        app.className = height / scale > 420 ? 'tall' : height / scale < 340 ? 'short' : 'wide';
        app.style.left = '0px'; app.style.top = '0px';
    }
    document.addEventListener('keydown', function (event) {
        var map = {37:'left',38:'up',39:'right',40:'down',13:'enter',70:'fn',67:'upload',84:'filter',46:'ticks',80:'day',27:'menu',77:'menu'};
        if (map[event.keyCode]) { event.preventDefault(); key(map[event.keyCode]); }
    }, false);
    document.addEventListener('click', function (event) {
        var target = event.target;
        while (target && target.tagName !== 'BUTTON') target = target.parentNode;
        if (target) {
            var i;
            for (i = 0; i < items.length; i++) if (items[i] === target) focus(i);
            action(target.getAttribute('data-action'), target);
        }
    }, false);
    window.addEventListener('resize', resize, false);
    window.addEventListener('load', resize, false);
    window.STG = {
        library: library, progress: progress, key: key, dial: dial, resize: resize, thumbnails: receiveThumbnails,
        network: function (data) { text('wifi', data.wifi ? 'Wi-Fi ON' : 'Wi-Fi OFF'); },
        scanning: scanProgress, unscanned: unscanned, device: device,
        storageDenied: function () {
            text('library-count', 'STORAGE PERMISSION REQUIRED');
            notify('Allow storage permission in Android settings, then scan again.');
        }
    };
    resize(); unscanned();
    window.addEventListener('unload', function () { clearTimeout(noticeTimer); }, false);
}());
