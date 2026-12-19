// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 dugcanlift
package org.androx.web;

/**
 * The web pages, as text, so they are tested on the JVM and need no Android asset packaging.
 * Rules (enforced by WebAssetsTest): no inline script or style, no external URLs, and the script
 * puts data on the page only with textContent, never as markup. No backslashes in the script,
 * because Java text blocks would reinterpret them.
 */
final class WebAssets {
    private WebAssets() {}

    static final String INDEX_HTML = """
            <!doctype html>
            <html lang="en">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Androx</title>
            <link rel="stylesheet" href="/style.css">
            </head>
            <body>
            <header><h1>Androx</h1><button id="logout" hidden>Log out</button></header>
            <main>
            <section id="login">
              <h2>Log in</h2>
              <p>On the phone, open Androx and tap "Show web login code". Type the code here.</p>
              <form id="login-form"><input id="code" autocomplete="off" autocapitalize="characters" maxlength="20" placeholder="Login code">
              <button type="submit">Log in</button></form>
              <p id="login-error" class="error"></p>
            </section>
            <section id="app" hidden>
              <h2>Nodes</h2>
              <div id="nodes"></div>
              <h2>Resource graph <span id="graph-title"></span></h2>
              <canvas id="graph" width="640" height="200"></canvas>
              <p class="legend"><span class="cpu">CPU %</span> <span class="battery">Battery %</span> <span class="mem">Free memory (scaled)</span></p>
              <h2>Workloads <span id="workloads-title"></span></h2>
              <p class="note">Simulated workloads: real virtual machines arrive with the Linux VM backend.</p>
              <div id="workloads"></div>
              <form id="start-form">
                <input id="w-name" placeholder="Name" maxlength="64" required>
                <input id="w-image" placeholder="Image, e.g. alpine" maxlength="128" required>
                <input id="w-mem" type="number" min="1" max="65536" value="128" required> MB
                <button type="submit">Start</button>
              </form>
              <p id="app-error" class="error"></p>
            </section>
            </main>
            <script src="/app.js"></script>
            </body>
            </html>
            """;

    static final String STYLE_CSS = """
            :root { color-scheme: light dark; --bg: #f7f7f5; --fg: #17181a; --card: #ffffff; --line: #d6d6d0;
                    --cpu: #1f6feb; --battery: #2a9d4b; --mem: #b45f06; --bad: #b3261e; }
            @media (prefers-color-scheme: dark) {
              :root { --bg: #131416; --fg: #ececec; --card: #1c1d20; --line: #34363b;
                      --cpu: #6ea8fe; --battery: #5fd07f; --mem: #f0a35e; --bad: #ff8a80; } }
            body { margin: 0; background: var(--bg); color: var(--fg); font: 16px/1.4 system-ui, sans-serif; }
            header { display: flex; justify-content: space-between; align-items: center; padding: 12px 20px; border-bottom: 1px solid var(--line); }
            h1 { margin: 0; font-size: 20px; }
            h2 { font-size: 16px; margin: 24px 0 8px; }
            main { max-width: 760px; margin: 0 auto; padding: 0 16px 40px; }
            button, input { font: inherit; padding: 8px 10px; border: 1px solid var(--line); border-radius: 6px; background: var(--card); color: var(--fg); }
            button { cursor: pointer; }
            input { min-width: 0; }
            .card { background: var(--card); border: 1px solid var(--line); border-radius: 8px; padding: 12px; margin: 8px 0; cursor: pointer; }
            .card.selected { outline: 2px solid var(--cpu); }
            .card .id { font-family: ui-monospace, monospace; font-size: 13px; }
            .card .meta { color: var(--fg); opacity: 0.75; font-size: 14px; }
            .offline { color: var(--bad); font-weight: 600; }
            .bar { height: 8px; background: var(--line); border-radius: 4px; margin: 4px 0 8px; }
            .bar > i { display: block; height: 100%; border-radius: 4px; }
            .row { display: flex; justify-content: space-between; align-items: center; gap: 8px; padding: 8px 0; border-bottom: 1px solid var(--line); }
            canvas { width: 100%; max-width: 640px; height: auto; background: var(--card); border: 1px solid var(--line); border-radius: 8px; }
            .legend span { margin-right: 14px; font-size: 14px; }
            .legend .cpu { color: var(--cpu); } .legend .battery { color: var(--battery); } .legend .mem { color: var(--mem); }
            .error { color: var(--bad); min-height: 1.4em; }
            .note { font-size: 14px; opacity: 0.75; }
            form { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin: 12px 0; }
            [hidden] { display: none !important; }
            """;

    static final String APP_JS = """
            (function () {
              'use strict';
              var selected = null;
              var timer = null;

              function el(id) { return document.getElementById(id); }
              function make(tag, cls, text) {
                var e = document.createElement(tag);
                if (cls) e.className = cls;
                if (text !== undefined) e.textContent = text;
                return e;
              }

              function call(method, path, params) {
                var opts = { method: method, credentials: 'same-origin', headers: { 'X-Androx': '1' } };
                if (method === 'POST') {
                  opts.headers['Content-Type'] = 'application/x-www-form-urlencoded';
                  opts.body = new URLSearchParams(params || {}).toString();
                }
                return fetch(path, opts).then(function (r) {
                  return r.json().catch(function () { return {}; }).then(function (data) {
                    if (r.status === 401 && path !== '/api/login') { showLogin(); throw new Error('login required'); }
                    if (!r.ok) throw new Error(data.error || ('request failed (' + r.status + ')'));
                    return data;
                  });
                });
              }

              function showLogin() {
                if (timer) { clearInterval(timer); timer = null; }
                el('login').hidden = false;
                el('app').hidden = true;
                el('logout').hidden = true;
              }

              function showApp() {
                el('login').hidden = true;
                el('app').hidden = false;
                el('logout').hidden = false;
                refresh();
                if (!timer) timer = setInterval(refresh, 5000);
              }

              function gb(bytes) { return (bytes / 1073741824).toFixed(1) + ' GB'; }

              function bar(value, colorVar) {
                var wrap = make('div', 'bar');
                var fill = make('i');
                fill.style.width = Math.max(0, Math.min(100, value)) + '%';
                fill.style.background = 'var(' + colorVar + ')';
                wrap.appendChild(fill);
                return wrap;
              }

              function renderNodes(nodes) {
                var box = el('nodes');
                box.textContent = '';
                if (selected === null && nodes.length) selected = nodes[0].id;
                nodes.forEach(function (n) {
                  var card = make('div', 'card' + (n.id === selected ? ' selected' : ''));
                  card.appendChild(make('div', 'id', (n.self ? 'This node ' : 'Peer ') + n.fingerprint));
                  card.appendChild(make('div', 'meta', n.address));
                  if (!n.online) {
                    card.appendChild(make('div', 'offline', 'Offline'));
                  } else if (n.cpu !== null) {
                    card.appendChild(make('div', 'meta', 'CPU ' + n.cpu + '%'));
                    card.appendChild(bar(n.cpu, '--cpu'));
                    card.appendChild(make('div', 'meta', 'Battery ' + n.battery + '%'));
                    card.appendChild(bar(n.battery, '--battery'));
                    card.appendChild(make('div', 'meta', 'Free memory ' + gb(n.memFree)));
                  } else {
                    card.appendChild(make('div', 'meta', 'Waiting for the first sample...'));
                  }
                  card.addEventListener('click', function () { selected = n.id; refresh(); });
                  box.appendChild(card);
                });
              }

              function drawGraph(samples) {
                var c = el('graph');
                var g = c.getContext('2d');
                var css = getComputedStyle(document.documentElement);
                g.clearRect(0, 0, c.width, c.height);
                g.strokeStyle = css.getPropertyValue('--line');
                g.lineWidth = 1;
                for (var y = 0; y <= 4; y++) {
                  g.beginPath(); g.moveTo(0, y * c.height / 4); g.lineTo(c.width, y * c.height / 4); g.stroke();
                }
                var online = samples.filter(function (s) { return s.online; });
                if (online.length < 2) return;
                var maxMem = Math.max.apply(null, online.map(function (s) { return s.memFree; })) || 1;
                function line(color, pick) {
                  g.strokeStyle = css.getPropertyValue(color);
                  g.lineWidth = 2;
                  g.beginPath();
                  samples.forEach(function (s, i) {
                    var x = i * c.width / Math.max(1, samples.length - 1);
                    var v = s.online ? pick(s) : 0;
                    var yy = c.height - 4 - (c.height - 8) * Math.max(0, Math.min(100, v)) / 100;
                    if (i === 0) g.moveTo(x, yy); else g.lineTo(x, yy);
                  });
                  g.stroke();
                }
                line('--cpu', function (s) { return s.cpu; });
                line('--battery', function (s) { return s.battery; });
                line('--mem', function (s) { return 100 * s.memFree / maxMem; });
              }

              function renderWorkloads(data) {
                var box = el('workloads');
                box.textContent = '';
                if (!data.workloads.length) box.appendChild(make('p', 'note', 'No workloads on this node.'));
                data.workloads.forEach(function (w) {
                  var row = make('div', 'row');
                  row.appendChild(make('span', '', w.name + ' (' + w.image + ', ' + w.memMb + ' MB) ' + w.state));
                  if (w.state === 'RUNNING') {
                    var b = make('button', '', 'Stop');
                    b.addEventListener('click', function () {
                      call('POST', '/api/stop', { node: selected, id: w.id }).then(refresh).catch(showError);
                    });
                    row.appendChild(b);
                  }
                  box.appendChild(row);
                });
                if (data.total > data.workloads.length) {
                  box.appendChild(make('p', 'note', 'Showing ' + data.workloads.length + ' of ' + data.total + '.'));
                }
              }

              function showError(e) { el('app-error').textContent = e.message; }

              function refresh() {
                call('GET', '/api/cluster').then(function (data) {
                  el('app-error').textContent = '';
                  renderNodes(data.nodes);
                  if (selected === null) return;
                  var node = data.nodes.filter(function (n) { return n.id === selected; })[0];
                  var label = node ? '(' + node.fingerprint + ')' : '';
                  el('graph-title').textContent = label;
                  el('workloads-title').textContent = label;
                  return call('GET', '/api/history?node=' + encodeURIComponent(selected)).then(function (h) {
                    drawGraph(h.samples);
                    if (node && node.online) {
                      return call('GET', '/api/workloads?node=' + encodeURIComponent(selected)).then(renderWorkloads);
                    }
                    el('workloads').textContent = '';
                  });
                }).catch(showError);
              }

              el('login-form').addEventListener('submit', function (ev) {
                ev.preventDefault();
                el('login-error').textContent = '';
                call('POST', '/api/login', { code: el('code').value }).then(function () {
                  el('code').value = '';
                  showApp();
                }).catch(function () { el('login-error').textContent = 'That code did not work. Get a new one on the phone.'; });
              });

              el('logout').addEventListener('click', function () {
                call('POST', '/api/logout', {}).then(showLogin).catch(showLogin);
              });

              el('start-form').addEventListener('submit', function (ev) {
                ev.preventDefault();
                call('POST', '/api/start', { node: selected, name: el('w-name').value, image: el('w-image').value, mem_mb: el('w-mem').value })
                  .then(function () { el('start-form').reset(); refresh(); }).catch(showError);
              });

              call('GET', '/api/cluster').then(showApp).catch(showLogin);
            })();
            """;
}
