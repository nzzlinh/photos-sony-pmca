/* Bundled UI: no network requests, fonts, animation loops, or full-size image buffers. */
(function () {
    var files = [], selected = {}, onlyNew = false, page = 0, screen = 'menu';
    var focusIndex = 0, items = [], busy = false, terminal = false, noticeTimer = null;
    var pageSize = 12, gridCount = 0, ready = false, storageBlocked = false;
    function el(id) { return document.getElementById(id); }
    function text(id, value) { el(id).textContent = value; }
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
        // Boolean signature is supported by Gingerbread; root overflow remains locked.
        if (items[focusIndex].scrollIntoView) items[focusIndex].scrollIntoView(false);
    }
    function collect() {
        items = el('screen-' + screen).getElementsByTagName('button');
        var i;
        for (i = 0; i < items.length; i++) items[i].className = items[i].className.replace(/ focused/g, '');
        focusIndex = 0; focus(0);
    }
    function show(next) {
        clearTimeout(noticeTimer); el('notice').style.display = 'none';
        el('screen-' + screen).className = el('screen-' + screen).className.replace(/ active/g, '');
        screen = next; el('screen-' + screen).className += ' active';
        if (screen === 'gallery') renderGallery(); else collect();
    }
    function visibleFiles() {
        var result = [], i;
        for (i = 0; i < files.length; i++) if (!onlyNew || !files[i].synced) result.push(files[i]);
        return result;
    }
    function selectionCount() {
        var count = 0, i;
        for (i = 0; i < files.length; i++) if (selected[files[i].id]) count++;
        return count;
    }
    function renderGallery() {
        var filtered = visibleFiles(), pages = Math.max(1, Math.ceil(filtered.length / pageSize));
        page = Math.max(0, Math.min(page, pages - 1));
        var grid = el('gallery-grid'), i, file, tile, badge, marker, title, detail;
        while (grid.firstChild) grid.removeChild(grid.firstChild);
        gridCount = Math.min(pageSize, Math.max(0, filtered.length - page * pageSize));
        for (i = 0; i < gridCount; i++) {
            file = filtered[page * pageSize + i]; tile = document.createElement('button');
            tile.className = 'photo' + (file.synced ? ' synced' : '') + (selected[file.id] ? ' selected' : '');
            tile.setAttribute('data-action', 'photo'); tile.setAttribute('data-id', file.id);
            tile.setAttribute('aria-pressed', selected[file.id] ? 'true' : 'false');
            badge = document.createElement('span'); badge.className = 'badge';
            badge.textContent = file.name.substring(file.name.lastIndexOf('.') + 1).toUpperCase();
            marker = document.createElement('span'); marker.className = 'marker';
            marker.textContent = selected[file.id] ? 'SELECTED' : file.synced ? 'SYNCED' : '● NEW';
            title = document.createElement('strong'); title.textContent = file.name;
            detail = document.createElement('small'); detail.textContent = (file.size / 1048576).toFixed(1) + ' MB';
            tile.appendChild(badge); tile.appendChild(marker); tile.appendChild(title); tile.appendChild(detail); grid.appendChild(tile);
        }
        text('selection-count', 'Selected: ' + selectionCount() + ' / ' + files.length);
        text('filter-label', onlyNew ? 'NEW ONLY' : 'SHOW ALL'); text('page-label', 'PAGE ' + (page + 1) + ' / ' + pages);
        el('empty-gallery').style.display = gridCount ? 'none' : 'block';
        text('empty-gallery', onlyNew ? 'All photos are synced. Press [C1] to show all.' : ready ? 'No supported photos on this card.' : 'Reading memory card…');
        collect();
    }
    function uploadSelected() {
        if (!ready) return notify(storageBlocked ? 'Allow storage permission in Android settings, then reopen the app.' : 'Reading memory card…');
        var ids = [], i;
        for (i = 0; i < files.length; i++) if (selected[files[i].id]) ids.push(files[i].id);
        if (!ids.length) return notify('Select photos with [OK] or press [Fn] to select new.');
        bridge('upload', JSON.stringify(ids));
    }
    function action(name, node) {
        if (busy && name !== 'cancel') return;
        var i, oldIndex = focusIndex;
        if (name === 'quick') { if (ready) bridge('upload', 'new'); else notify(storageBlocked ? 'Allow storage permission in Android settings, then reopen the app.' : 'Reading memory card…'); }
        else if (name === 'gallery') { page = 0; show('gallery'); }
        else if (name === 'settings') show('settings');
        else if (name === 'menu') show('menu');
        else if (name === 'photo') { var id = node.getAttribute('data-id'); selected[id] = !selected[id]; renderGallery(); focus(oldIndex); }
        else if (name === 'select-new') { selected = {}; for (i = 0; i < files.length; i++) if (!files[i].synced) selected[files[i].id] = true; renderGallery(); }
        else if (name === 'filter') { onlyNew = !onlyNew; page = 0; renderGallery(); }
        else if (name === 'previous') { page--; renderGallery(); }
        else if (name === 'next') { page++; renderGallery(); }
        else if (name === 'selected-upload') uploadSelected();
        else if (name === 'provider') notify('Google Photos is the existing backend. Rclone will be added later.');
        else if (name === 'cancel') { if (terminal) show('menu'); else bridge('cancel'); }
        else bridge(name);
    }
    function key(name) {
        if (name === 'menu') { if (busy) bridge('cancel'); else if (screen !== 'menu') show('menu'); else bridge('exit'); return; }
        if (screen === 'gallery' && name === 'fn') { action('select-new'); return; }
        if (screen === 'gallery' && name === 'filter') { action('filter'); return; }
        if (name === 'enter') { if (items[focusIndex]) action(items[focusIndex].getAttribute('data-action'), items[focusIndex]); return; }
        if (name === 'up' || name === 'down' || name === 'left' || name === 'right')
            focus(STGNavigation.next(focusIndex, name, items.length, screen === 'menu' ? 2 : screen === 'gallery' ? 4 : 1, screen === 'gallery' ? gridCount : 0));
    }
    function library(data) {
        var i, newCount = 0, oldIndex = focusIndex;
        files = data.files; selected = {}; ready = true; storageBlocked = false;
        for (i = 0; i < files.length; i++) if (!files[i].synced) newCount++;
        text('smart-title', 'Smart Sync New (' + newCount + ')');
        text('library-count', files.length + ' ON CARD  /  ' + newCount + ' NEW  /  ' + (files.length - newCount) + ' SYNCED');
        text('storage', 'SD: ' + Number(data.freeGb).toFixed(1) + ' GB FREE');
        text('wifi', data.wifi ? 'NETWORK CONNECTED' : 'NETWORK OFFLINE');
        text('battery', data.battery >= 0 ? 'BAT ' + data.battery + '%' : 'BAT —');
        text('raw-state', data.raw ? 'ON' : 'OFF'); text('keepalive-state', data.keepAlive ? 'ENABLED' : 'DISABLED');
        if (screen === 'gallery') renderGallery();
        if (screen === 'settings') focus(oldIndex);
    }
    function progress(data) {
        var connecting = data.stage === 'connecting', stopping = data.stage === 'stopping';
        terminal = data.stage === 'done' || data.stage === 'error'; busy = !terminal;
        var nextScreen = connecting ? 'connecting' : 'uploading';
        if (screen !== nextScreen) show(nextScreen);
        if (connecting) {
            text('connecting-status-detail', data.detail);
            el('connecting-progress-bar').style.width = data.detail.indexOf('Google') >= 0 ? '65%' : '20%';
        } else {
            text('upload-title', data.stage === 'error' ? 'Upload needs attention.' : terminal ? 'Back to making memories.' : stopping ? 'Stopping safely.' : 'Uploading your memories.');
            text('upload-filename', data.filename || (terminal ? data.completed + ' / ' + data.total + ' files completed' : 'Current request'));
            text('upload-status-text', data.detail);
            el('upload-progress-bar').style.width = (data.total ? data.completed / data.total * 100 : 0) + '%';
            var mb = data.bytes / 1048576, average = mb / data.seconds;
            text('transferred-bytes', mb.toFixed(1) + ' MB completed');
            text('upload-speed', average > 0 ? 'Avg ' + average.toFixed(2) + ' MB/s' : 'Average —');
            text('remaining-time', 'ETA —');
            text('upload-note', stopping ? 'The current request must finish before returning.' : 'File-level progress · live byte telemetry is unavailable.');
            el('upload-control').setAttribute('data-action', terminal ? 'menu' : 'cancel');
            text('upload-control', terminal ? '[OK] Return to Menu' : stopping ? 'Stop requested' : '[MENU] Cancel Upload');
        }
    }
    function resize() {
        var width = document.documentElement.clientWidth || window.innerWidth;
        var height = document.documentElement.clientHeight || window.innerHeight;
        if (!width || !height) return;
        var scale = Math.min(width / 854, height / 480), app = el('app');
        // CSS zoom scales layout as well as painting on Gingerbread WebKit.
        // Avoid mixing a desktop viewport, overview scaling and CSS transforms.
        app.style.zoom = scale;
        app.style.left = Math.max(0, (width / scale - 854) / 2) + 'px';
        app.style.top = Math.max(0, (height / scale - 480) / 2) + 'px';
    }
    function clock() {
        var date = new Date(), h = date.getHours(), m = date.getMinutes();
        text('clock', (h < 10 ? '0' : '') + h + ':' + (m < 10 ? '0' : '') + m);
    }
    document.addEventListener('keydown', function (event) {
        var map = {37:'left',38:'up',39:'right',40:'down',13:'enter',70:'fn',67:'filter',27:'menu',77:'menu'};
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
        library: library, progress: progress, key: key, resize: resize,
        loading: function () { ready = false; },
        storageDenied: function () {
            ready = false; storageBlocked = true;
            text('library-count', 'STORAGE PERMISSION REQUIRED');
            notify('Allow storage permission in Android settings, then reopen the app.');
        }
    };
    resize(); clock(); collect();
    var clockTimer = setInterval(clock, 30000);
    window.addEventListener('unload', function () { clearInterval(clockTimer); clearTimeout(noticeTimer); }, false);
}());
