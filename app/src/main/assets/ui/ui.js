/* Bundled UI: no network requests, fonts, animation loops, or full-size image buffers. */
(function () {
    var files = [], selected = {}, onlyNew = false, page = 0, screen = 'menu';
    var focusIndex = 0, items = [], busy = false, terminal = false, noticeTimer = null;
    var pageSize = 12, gridCount = 0, ready = false, storageBlocked = false, photoDate = "";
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
        var grid = el('gallery-grid'), i, file, tile, badge, marker, title;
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
            marker.textContent = selected[file.id] ? '✓' : file.synced ? 'SYNCED' : 'NEW';
            title = document.createElement('strong'); title.textContent = file.name;
            tile.appendChild(badge); tile.appendChild(marker); tile.appendChild(title); grid.appendChild(tile);
        }
        text('selection-count', selectionCount() + ' selected');
        text('filter-label', onlyNew ? 'NEW' : 'ALL'); text('page-label', (page + 1) + ' / ' + pages);
        el('empty-gallery').style.display = gridCount ? 'none' : 'block';
        text('empty-gallery', onlyNew ? 'No new photos' : ready ? 'No photos' : 'Reading card…');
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
        if (name === 'quick') { if (ready && photoDate) bridge('upload', 'today'); else if (ready) notify('No capture date available. Use Select Photos.'); else notify(storageBlocked ? 'Allow storage permission in Android settings, then reopen the app.' : 'Reading memory card…'); }
        else if (name === 'gallery') { page = 0; show('gallery'); }
        else if (name === 'settings') show('settings');
        else if (name === 'menu') show('menu');
        else if (name === 'photo') { var id = node.getAttribute('data-id'); selected[id] = !selected[id]; renderGallery(); focus(oldIndex); }
        else if (name === 'select-new') { selected = {}; for (i = 0; i < files.length; i++) if (!files[i].synced) selected[files[i].id] = true; renderGallery(); }
        else if (name === 'filter') { onlyNew = !onlyNew; page = 0; renderGallery(); }
        else if (name === 'previous') { page--; renderGallery(); }
        else if (name === 'next') { page++; renderGallery(); }
        else if (name === 'selected-upload') uploadSelected();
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
        var i, newCount = 0, todayCount = 0, oldIndex = focusIndex;
        files = data.files; selected = {}; ready = true; storageBlocked = false;
        photoDate = data.photoDate || '';
        for (i = 0; i < files.length; i++) if (!files[i].synced) {
            newCount++;
            if (files[i].today) todayCount++;
        }
        text('sync-title', 'Sync Today (' + todayCount + ')');
        text('photo-date', photoDate ? 'Photo date ' + photoDate : 'Photo date —');
        text('library-count', files.length + ' photos · ' + newCount + ' new');
        text('storage', 'SD ' + Number(data.freeGb).toFixed(1) + ' GB');
        text('wifi', data.wifi ? 'Wi-Fi ON' : 'Wi-Fi OFF');
        text('battery', data.battery >= 0 ? data.battery + '%' : '—');
        text('raw-state', data.raw ? 'ON' : 'OFF'); text('keepalive-state', data.keepAlive ? 'ON' : 'OFF');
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
            text('upload-title', data.stage === 'error' ? 'Upload failed' : terminal ? 'Complete' : stopping ? 'Stopping' : 'Uploading');
            text('upload-filename', data.filename || (terminal ? data.completed + ' / ' + data.total : 'Current request'));
            text('upload-status-text', data.detail);
            el('upload-progress-bar').style.width = (data.total ? (data.completed + (data.fileProgress || 0) / 100) / data.total * 100 : 0) + '%';
            el('upload-control').setAttribute('data-action', terminal ? 'menu' : 'cancel');
            text('upload-control', terminal ? 'OK: Menu' : stopping ? 'Stopping…' : 'Menu: Stop');
        }
    }
    function resize() {
        var width = document.documentElement.clientWidth || window.innerWidth;
        var height = document.documentElement.clientHeight || window.innerHeight;
        if (!width || !height) return;
        var scale = width / 854, app = el('app');
        // Preserve width scaling and let the layout fill the camera's actual aspect ratio.
        app.style.zoom = scale;
        app.style.height = (height / scale) + 'px';
        el('main').style.height = (height / scale - 36) + 'px';
        app.style.left = '0px'; app.style.top = '0px';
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
        network: function (data) { text('wifi', data.wifi ? 'Wi-Fi ON' : 'Wi-Fi OFF'); },
        loading: function () { ready = false; },
        storageDenied: function () {
            ready = false; storageBlocked = true;
            text('library-count', 'STORAGE PERMISSION REQUIRED');
            notify('Allow storage permission in Android settings, then reopen the app.');
        }
    };
    resize(); collect();
    window.addEventListener('unload', function () { clearTimeout(noticeTimer); }, false);
}());
