/* Runs only in the browser: nothing is stored or sent anywhere except to Google's own sign-in page. */
(function () {
    'use strict';
    var CLIENT_ID = '913472453188-op7jgn9t0efr12ho2qolj495ep996tl5.apps.googleusercontent.com';
    var REDIRECT = 'https://nzzlinh.github.io/photos-login/';
    var SCOPE = 'https://www.googleapis.com/auth/photoslibrary.appendonly';
    var MARGIN = 2; // White modules around the code.
    var REASONS = {access_denied: 'Access was not allowed.'};

    function show(id) { document.getElementById(id).hidden = false; }
    /* SVG keeps the code sharp at every size. */
    function draw(text) {
        var code = qrcode(0, 'L'), svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        var path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
        var back = document.createElementNS('http://www.w3.org/2000/svg', 'rect'), d = '', x, y, size;
        code.addData(text);
        code.make();
        size = code.getModuleCount() + 2 * MARGIN;
        for (y = 0; y < code.getModuleCount(); y++) for (x = 0; x < code.getModuleCount(); x++)
            if (code.isDark(y, x)) d += 'M' + (x + MARGIN) + ' ' + (y + MARGIN) + 'h1v1h-1z';
        svg.setAttribute('viewBox', '0 0 ' + size + ' ' + size);
        svg.setAttribute('shape-rendering', 'crispEdges');
        back.setAttribute('width', size);
        back.setAttribute('height', size);
        back.setAttribute('fill', '#fff');
        path.setAttribute('d', d);
        svg.appendChild(back);
        svg.appendChild(path);
        document.getElementById('qr').appendChild(svg);
    }

    var answer = new URLSearchParams(window.location.search);
    var link = /^#([\w-]{43})\.([\w-]{11})$/.exec(window.location.hash);
    if (answer.get('code') && /^[\w-]{11}$/.test(answer.get('state') || '')) {
        draw('PHOTOS1:' + answer.get('state') + ':' + answer.get('code'));
        document.body.className = 'showing-code';
        show('code');
        if (navigator.wakeLock) navigator.wakeLock.request('screen').catch(function () {});
    } else if (answer.get('error')) {
        document.getElementById('reason').textContent = REASONS[answer.get('error')] || 'Google could not complete the sign-in.';
        show('problem');
    } else if (link) {
        document.getElementById('continue').href = 'https://accounts.google.com/o/oauth2/v2/auth?' + new URLSearchParams({
            client_id: CLIENT_ID, redirect_uri: REDIRECT, response_type: 'code', scope: SCOPE,
            access_type: 'offline', prompt: 'consent', state: link[2],
            code_challenge: link[1], code_challenge_method: 'S256'
        });
        show('start');
    } else show('about');
}());
