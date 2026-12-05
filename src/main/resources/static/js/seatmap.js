/*
 * SeatSync seat map.
 *
 *  - Draws the auditorium as SVG: rows are arcs around the stage, split into three blocks by
 *    two aisles, with a cross-aisle between price tiers.
 *  - Holds and releases seats through the JSON API, sending the CSRF token on every write.
 *  - Applies live deltas pushed over Server-Sent Events. A delta carries the current public
 *    state of only the seats that changed, so the page never re-downloads the whole map.
 *  - Keyboard: one seat is in the tab order at a time; arrow keys move, Enter or Space toggles.
 */
(function () {
    'use strict';

    var SVG_NS = 'http://www.w3.org/2000/svg';
    var page = document.getElementById('seat-page');
    if (!page) { return; }

    var eventId = page.dataset.eventId;
    var maxSeats = Number(page.dataset.maxSeats);
    var holdMinutes = Number(page.dataset.holdMinutes) || 10;

    var ui = {
        hall: document.getElementById('hall'),
        cart: document.getElementById('cart'),
        total: document.getElementById('total'),
        clock: document.getElementById('clock'),
        clockNote: document.getElementById('clock-note'),
        msg: document.getElementById('msg'),
        pay: document.getElementById('pay'),
        release: document.getElementById('release'),
        form: document.getElementById('pay-form'),
        tip: document.getElementById('tip'),
        live: document.getElementById('live'),
        available: document.getElementById('c-available'),
        held: document.getElementById('c-held'),
        booked: document.getElementById('c-booked')
    };

    var csrf = { header: meta('_csrf_header'), token: meta('_csrf') };
    var CATEGORY = { VIP: 'VIP', GOLD: 'Gold', SILVER: 'Silver' };

    /* Layout constants, in SVG user units. */
    var G = { r0: 310, rowGap: 25, sectionGap: 18, pitch: 23.5, aisle: 13, seatW: 19, seatH: 16.5 };

    var seats = new Map();     // id -> seat record
    var byLabel = new Map();   // "C7" -> seat record
    var grid = [];             // grid[rowIndex] = [ids in seat order]
    var mine = new Set();
    var busy = new Set();
    var built = false;
    var paying = false;
    var fetching = false;
    var buffered = [];
    var secondsLeft = 0;
    var heldCount = 0;
    var focusId = null;
    var tipSeat = null;
    var wentOffline = false;

    // ------------------------------------------------------------------ helpers

    function meta(name) {
        var m = document.querySelector('meta[name="' + name + '"]');
        return m ? m.getAttribute('content') : null;
    }

    function rupees(n) { return '₹' + Number(n || 0).toLocaleString('en-IN'); }
    function pad2(n) { return String(n).padStart(2, '0'); }

    function svg(tag, attrs, parent) {
        var node = document.createElementNS(SVG_NS, tag);
        Object.keys(attrs || {}).forEach(function (k) { node.setAttribute(k, attrs[k]); });
        if (parent) { parent.appendChild(node); }
        return node;
    }

    function api(path, method, body) {
        method = method || 'GET';
        var headers = { 'Accept': 'application/json' };
        if (body !== undefined) { headers['Content-Type'] = 'application/json'; }
        if (method !== 'GET' && csrf.header && csrf.token) { headers[csrf.header] = csrf.token; }
        return fetch(path, {
            method: method,
            headers: headers,
            credentials: 'same-origin',
            body: body === undefined ? undefined : JSON.stringify(body)
        }).then(function (res) {
            return res.json().catch(function () { return null; }).then(function (data) {
                if (!res.ok) {
                    var err = new Error((data && data.message) || ('Request failed (' + res.status + ')'));
                    err.code = data && data.code;
                    err.details = (data && data.details) || [];
                    throw err;
                }
                return data;
            });
        });
    }

    function say(kind, text, details) {
        ui.msg.textContent = '';
        if (!text) { return; }
        var p = document.createElement('p');
        p.className = kind === 'ok' ? 'alert alert-ok' : 'alert';
        p.textContent = text;
        (details || []).forEach(function (d) {
            p.appendChild(document.createElement('br'));
            p.appendChild(document.createTextNode('— ' + d));
        });
        ui.msg.appendChild(p);
    }

    // ------------------------------------------------------------------ drawing

    function aisleIndexes(n) {
        if (n < 10) { return []; }
        var side = Math.round(n * 0.28);
        return [side, n - side];
    }

    function polar(r, theta) {
        return { x: r * Math.sin(theta), y: r * Math.cos(theta) };
    }

    function buildHall(snapshot) {
        var root = svg('svg', { role: 'group',
            'aria-label': 'Seat map. The ' + (page.dataset.front || 'stage').toLowerCase() + ' is at the top.' });
        var defs = svg('defs', {}, root);
        var hatch = svg('pattern', {
            id: 'hatch', width: 4, height: 4, patternUnits: 'userSpaceOnUse', patternTransform: 'rotate(45)'
        }, defs);
        svg('rect', { 'class': 'hatch-bg', width: 4, height: 4 }, hatch);
        svg('line', { 'class': 'hatch-line', x1: 0, y1: 0, x2: 0, y2: 4 }, hatch);

        var rowKeys = Object.keys(snapshot.rows);

        // Seat positions along each row, before bending the row into an arc.
        var layouts = rowKeys.map(function (rowLabel) {
            var n = snapshot.rows[rowLabel].length;
            var aisles = aisleIndexes(n);
            var offsets = [];
            var s = 0;
            for (var i = 0; i < n; i++) {
                if (i > 0) { s += G.pitch + (aisles.indexOf(i) >= 0 ? G.aisle : 0); }
                offsets.push(s);
            }
            return { offsets: offsets, mid: s / 2 };
        });

        // Venues range from a 12-seat-wide tasting table to a 32-seat-wide stadium. The radius of
        // the front row grows with the widest row, so no row bends more than about 36 degrees
        // either side of centre: a gentle fan, never a horseshoe.
        var widestHalf = Math.max.apply(null, layouts.map(function (l) { return l.mid; }));
        var r0 = Math.max(G.r0, (widestHalf + G.pitch) / 0.62);

        var minX = 0, maxX = 0, maxY = 0, minY = Infinity;
        var r = r0;
        var previousCategory = null;
        var sections = [];
        var guides = svg('g', {}, root);
        var labels = svg('g', {}, root);
        var layer = svg('g', {}, root);

        rowKeys.forEach(function (rowLabel, rowIndex) {
            var list = snapshot.rows[rowLabel];
            var category = list[0].category;
            if (previousCategory !== null && category !== previousCategory) { r += G.sectionGap; }
            if (category !== previousCategory) { sections.push({ r: r, category: category, price: list[0].price }); }
            previousCategory = category;

            var offsets = layouts[rowIndex].offsets;
            var mid = layouts[rowIndex].mid;
            var ids = [];

            list.forEach(function (seat, col) {
                var theta = (offsets[col] - mid) / r;
                var p = polar(r, theta);
                var g = svg('g', {
                    'class': 'seat',
                    role: 'button',
                    tabindex: '-1',
                    'data-id': seat.id,
                    transform: 'translate(' + p.x.toFixed(2) + ' ' + p.y.toFixed(2) + ') rotate(' + (-theta * 180 / Math.PI).toFixed(2) + ')'
                }, layer);
                svg('rect', { x: -G.seatW / 2, y: -G.seatH / 2, width: G.seatW, height: G.seatH, rx: 3.2 }, g);
                svg('text', { x: 0, y: 0.6 }, g).textContent = seat.seatNumber;

                var record = {
                    id: seat.id, label: seat.label, row: rowLabel, num: seat.seatNumber,
                    category: seat.category, price: seat.price, status: null,
                    el: g, rowIndex: rowIndex, col: col
                };
                seats.set(seat.id, record);
                byLabel.set(seat.label, record);
                ids.push(seat.id);
                minX = Math.min(minX, p.x - 14);
                maxX = Math.max(maxX, p.x + 14);
                maxY = Math.max(maxY, p.y + 14);
                minY = Math.min(minY, p.y - 14);
            });

            var endTheta = (mid + G.pitch * 0.95) / r;

            // A faint guide along the row, from letter to letter. On curved rows the middle of
            // one row sits level with the ends of the next, so without it the eye picks the
            // wrong letter. Drawn first, so the seats sit on top of it.
            var gl = polar(r, -endTheta + 0.035), gr = polar(r, endTheta - 0.035);
            svg('path', {
                'class': 'row-guide',
                d: 'M' + gl.x.toFixed(2) + ' ' + gl.y.toFixed(2)
                    + ' A' + r + ' ' + r + ' 0 0 0 ' + gr.x.toFixed(2) + ' ' + gr.y.toFixed(2)
            }, guides);

            [-1, 1].forEach(function (side) {
                var p = polar(r, side * endTheta);
                svg('text', { 'class': 'row-label', x: p.x.toFixed(2), y: p.y.toFixed(2) }, labels).textContent = rowLabel;
                minX = Math.min(minX, p.x - 10);
                maxX = Math.max(maxX, p.x + 10);
                minY = Math.min(minY, p.y - 10);
            });

            grid.push(ids);
            r += G.rowGap;
        });

        // Price tier names sit in the cross-aisle above the first row of each tier.
        sections.forEach(function (sec) {
            svg('text', { 'class': 'section-label', x: 0, y: (sec.r - 19).toFixed(1) }, labels)
                .textContent = (CATEGORY[sec.category] || sec.category).toUpperCase() + ' · ' + rupees(sec.price);
        });

        // The stage: a curved band, concentric with the rows, about 70% as wide as the front row.
        var outer = r0 - 34;
        var inner = r0 - 62;
        var half = Math.min(0.62, Math.max(0.25, layouts[0].mid * 0.7 / outer));
        var a = polar(outer, -half), b = polar(outer, half), c = polar(inner, half), d = polar(inner, -half);
        svg('path', {
            'class': 'stage-shape',
            d: 'M' + a.x.toFixed(2) + ' ' + a.y.toFixed(2)
                + ' A' + outer + ' ' + outer + ' 0 0 0 ' + b.x.toFixed(2) + ' ' + b.y.toFixed(2)
                + ' L' + c.x.toFixed(2) + ' ' + c.y.toFixed(2)
                + ' A' + inner + ' ' + inner + ' 0 0 1 ' + d.x.toFixed(2) + ' ' + d.y.toFixed(2) + ' Z'
        }, labels);
        svg('text', { 'class': 'stage-text', x: 0, y: ((outer + inner) / 2 + 5).toFixed(1) }, labels)
            .textContent = page.dataset.front || 'STAGE';

        minY = Math.min(minY, d.y - 12);
        var width = Math.max(-minX, maxX) * 2;
        root.setAttribute('viewBox', [(-width / 2).toFixed(1), minY.toFixed(1), width.toFixed(1), (maxY - minY + 10).toFixed(1)].join(' '));
        // Big halls fill the column; small ones stop growing once a seat is about 32 px wide.
        root.style.maxWidth = Math.round(width * 1.7) + 'px';

        ui.hall.appendChild(root);
        wireHall(root);
    }

    // ------------------------------------------------------------------ seat state

    function statusWord(s) {
        if (s.status === 'BOOKED') { return 'sold'; }
        if (s.status === 'HELD') { return mine.has(s.id) ? 'held by you' : 'on hold for someone else'; }
        return 'free';
    }

    function setStatus(id, status, flashIfTaken) {
        var s = seats.get(id);
        if (!s) { return; }
        var previous = s.status;
        s.status = status;
        var isMine = status === 'HELD' && mine.has(id);
        var cls = status === 'BOOKED' ? 'sold' : status === 'HELD' ? (isMine ? 'mine' : 'held') : '';
        s.el.setAttribute('class', 'seat' + (cls ? ' ' + cls : ''));
        s.el.setAttribute('aria-pressed', isMine ? 'true' : 'false');
        s.el.setAttribute('aria-disabled', !isMine && status !== 'AVAILABLE' ? 'true' : 'false');
        s.el.setAttribute('aria-label', 'Row ' + s.row + ' seat ' + s.num + ', ' + (CATEGORY[s.category] || s.category)
            + ', ' + rupees(s.price) + ', ' + statusWord(s));
        if (flashIfTaken && previous === 'AVAILABLE' && status !== 'AVAILABLE' && !isMine) {
            flash(s.el);
        }
        // Keep an open tooltip truthful when the seat under it changes.
        if (tipSeat === id && !ui.tip.hidden) {
            fillTip(s);
        }
    }

    function flash(el) {
        el.classList.remove('taken');
        window.requestAnimationFrame(function () {
            el.classList.add('taken');
            window.setTimeout(function () { el.classList.remove('taken'); }, 1100);
        });
    }

    function counters(available, held, booked) {
        ui.available.textContent = available;
        ui.held.textContent = held;
        ui.booked.textContent = booked;
    }

    function syncMine(holds) {
        var now = new Set(holds.map(function (h) { return h.id; }));
        Array.from(mine).forEach(function (id) {
            if (!now.has(id)) {
                mine.delete(id);
                var s = seats.get(id);
                if (s) { setStatus(id, s.status); }
            }
        });
        now.forEach(function (id) {
            mine.add(id);
            setStatus(id, 'HELD');
        });
    }

    function applySnapshot(snap) {
        if (!built) {
            buildHall(snap);
            built = true;
        }
        mine.clear();
        Object.keys(snap.rows).forEach(function (row) {
            snap.rows[row].forEach(function (seat) { if (seat.mine) { mine.add(seat.id); } });
        });
        Object.keys(snap.rows).forEach(function (row) {
            snap.rows[row].forEach(function (seat) { setStatus(seat.id, seat.status, false); });
        });
        counters(snap.available, snap.held, snap.booked);
        renderCart(snap.myHolds, snap.myHoldTotal, snap.myHoldSecondsLeft);
        if (focusId === null) { setFocusable(firstFocusable()); }

        // Deltas that arrived while this snapshot was in flight may be newer than it.
        var newer = buffered.filter(function (d) { return d.v > snap.version; });
        buffered = [];
        newer.forEach(applyDelta);
    }

    function applyDelta(delta) {
        if (fetching) { buffered.push(delta); }
        var lostMine = false;
        delta.seats.forEach(function (st) {
            if (mine.has(st.id) && st.s !== 'HELD') {
                mine.delete(st.id);
                lostMine = true;
            }
            setStatus(st.id, st.s, true);
        });
        counters(delta.available, delta.held, delta.booked);
        if (lostMine && !paying) { refreshCart(); }
    }

    function loadSnapshot() {
        fetching = true;
        return api('/api/events/' + eventId + '/seats')
            .then(applySnapshot)
            .catch(function (e) { say('err', e.message); })
            .then(function () { fetching = false; });
    }

    function refreshCart() {
        return api('/api/events/' + eventId + '/holds').then(function (h) {
            syncMine(h.holds);
            renderCart(h.holds, h.total, h.secondsLeft);
        }).catch(function () { /* the periodic resync will catch up */ });
    }

    // ------------------------------------------------------------------ the stub

    function renderCart(holds, total, seconds) {
        ui.cart.textContent = '';
        holds.forEach(function (h) {
            var li = document.createElement('li');
            var tag = document.createElement('span');
            tag.className = 'seat-tag';
            tag.textContent = h.rowLabel + '-' + pad2(h.seatNumber);
            var tier = document.createElement('span');
            tier.className = 'tier';
            tier.textContent = CATEGORY[h.category] || h.category;
            var price = document.createElement('span');
            price.textContent = rupees(h.price);
            var x = document.createElement('button');
            x.type = 'button';
            x.className = 'x';
            x.textContent = '×';
            x.setAttribute('aria-label', 'Release seat ' + h.label);
            x.addEventListener('click', function () { toggle(h.id); });
            li.append(tag, tier, price, x);
            ui.cart.appendChild(li);
        });

        heldCount = holds.length;
        ui.total.textContent = rupees(total);
        ui.release.disabled = heldCount === 0 || paying;
        if (!paying) {
            ui.pay.disabled = heldCount === 0;
            ui.pay.textContent = heldCount ? 'Pay ' + rupees(total) : 'Pay';
        }
        secondsLeft = heldCount ? seconds : 0;
        ui.clockNote.textContent = heldCount
            ? heldCount + (heldCount === 1 ? ' seat is' : ' seats are') + ' yours until the clock runs out.'
            : 'Nothing held yet. Pick up to ' + maxSeats + ' seats.';
        paintClock();
    }

    function paintClock() {
        if (!heldCount) {
            // Idle: show the full hold a customer would get, greyed out.
            ui.clock.textContent = pad2(holdMinutes) + ':00';
            ui.clock.className = 'clock display idle';
            return;
        }
        ui.clock.textContent = pad2(Math.floor(secondsLeft / 60)) + ':' + pad2(secondsLeft % 60);
        ui.clock.className = 'clock display' + (secondsLeft <= 30 ? ' danger' : secondsLeft <= 120 ? ' warn' : '');
    }

    // ------------------------------------------------------------------ actions

    function toggle(id) {
        var s = seats.get(id);
        if (!s || paying || busy.has(id)) { return; }

        if (mine.has(id)) {
            busy.add(id);
            api('/api/events/' + eventId + '/holds/' + id, 'DELETE').then(function (res) {
                mine.delete(id);
                setStatus(id, 'AVAILABLE');
                syncMine(res.holds);
                renderCart(res.holds, res.total, res.secondsLeft);
                say(null);
            }).catch(function (e) { say('err', e.message); })
                .then(function () { busy.delete(id); });
            return;
        }

        if (s.status !== 'AVAILABLE') { return; }
        if (mine.size >= maxSeats) {
            say('err', 'You can hold at most ' + maxSeats + ' seats at a time.');
            return;
        }

        busy.add(id);
        api('/api/events/' + eventId + '/holds', 'POST', { seatIds: [id] }).then(function (res) {
            if (res.success) {
                syncMine(res.holds);
                renderCart(res.holds, res.total, res.secondsLeft);
                say(null);
            } else {
                say('err', res.message);
                res.conflicts.forEach(function (label) {
                    var lost = byLabel.get(label);
                    if (lost) { setStatus(lost.id, 'HELD'); flash(lost.el); }
                });
            }
        }).catch(function (e) {
            say('err', e.message);
            if (e.code === 'SEAT_UNAVAILABLE') { loadSnapshot(); }
        }).then(function () { busy.delete(id); });
    }

    ui.release.addEventListener('click', function () {
        api('/api/events/' + eventId + '/holds', 'DELETE').then(function (res) {
            Array.from(mine).forEach(function (id) { mine.delete(id); setStatus(id, 'AVAILABLE'); });
            renderCart(res.holds, res.total, res.secondsLeft);
            say('ok', 'Your seats are back on sale.');
        }).catch(function (e) { say('err', e.message); });
    });

    ui.form.addEventListener('submit', function (ev) {
        ev.preventDefault();
        if (paying || heldCount === 0) { return; }
        paying = true;
        ui.pay.disabled = true;
        ui.release.disabled = true;
        ui.pay.textContent = 'Charging card…';
        say('ok', 'Payment in progress. Your seats stay locked until it finishes.');

        var f = ui.form.elements;
        api('/api/events/' + eventId + '/checkout', 'POST', {
            customerName: f.customerName.value.trim(),
            customerEmail: f.customerEmail.value.trim(),
            cardNumber: f.cardNumber.value.replace(/\s+/g, ''),
            cvv: f.cvv.value.trim()
        }).then(function (res) {
            window.location.assign(res.redirect);
        }).catch(function (e) {
            paying = false;
            say('err', e.message, e.details);
            refreshCart().then(function () {
                if (e.code !== 'PAYMENT_DECLINED' && e.code !== 'VALIDATION_FAILED') { loadSnapshot(); }
            });
        });
    });

    // ------------------------------------------------------------------ hall interaction

    function seatFrom(target) {
        var g = target && target.closest ? target.closest('.seat') : null;
        return g ? seats.get(Number(g.getAttribute('data-id'))) : null;
    }

    function firstFocusable() {
        for (var r = 0; r < grid.length; r++) {
            for (var c = 0; c < grid[r].length; c++) {
                var s = seats.get(grid[r][c]);
                if (s.status === 'AVAILABLE' || mine.has(s.id)) { return s.id; }
            }
        }
        return grid.length ? grid[0][0] : null;
    }

    function setFocusable(id, moveFocus) {
        if (id === null || id === undefined) { return; }
        if (focusId !== null && seats.has(focusId)) { seats.get(focusId).el.setAttribute('tabindex', '-1'); }
        focusId = id;
        var s = seats.get(id);
        s.el.setAttribute('tabindex', '0');
        if (moveFocus) { s.el.focus(); }
    }

    function move(s, dRow, dCol) {
        var row = Math.min(grid.length - 1, Math.max(0, s.rowIndex + dRow));
        var cols = grid[row];
        var col = dRow === 0 ? s.col + dCol : Math.round(s.col * (cols.length - 1) / Math.max(1, grid[s.rowIndex].length - 1));
        col = Math.min(cols.length - 1, Math.max(0, col));
        setFocusable(cols[col], true);
    }

    function fillTip(s) {
        ui.tip.textContent = '';
        var head = document.createElement('strong');
        head.textContent = 'Row ' + s.row + ' · Seat ' + pad2(s.num);
        var line = document.createElement('span');
        line.textContent = (CATEGORY[s.category] || s.category) + ' · ' + rupees(s.price);
        var st = document.createElement('span');
        st.className = 'st';
        st.textContent = statusWord(s);
        ui.tip.append(head, line, document.createElement('br'), st);
    }

    function showTip(s, x, y) {
        tipSeat = s.id;
        fillTip(s);
        ui.tip.hidden = false;
        var w = ui.tip.offsetWidth;
        var h = ui.tip.offsetHeight;
        var left = Math.min(window.innerWidth - w - 8, x + 16);
        var top = y + h + 24 > window.innerHeight ? y - h - 12 : y + 18;
        ui.tip.style.left = left + 'px';
        ui.tip.style.top = top + 'px';
    }

    function hideTip() { ui.tip.hidden = true; tipSeat = null; }

    function wireHall(root) {
        root.addEventListener('click', function (ev) {
            var s = seatFrom(ev.target);
            if (s) {
                setFocusable(s.id);
                toggle(s.id);
            }
        });
        root.addEventListener('keydown', function (ev) {
            var s = seatFrom(ev.target);
            if (!s) { return; }
            switch (ev.key) {
                case 'Enter':
                case ' ': ev.preventDefault(); toggle(s.id); break;
                case 'ArrowLeft': ev.preventDefault(); move(s, 0, -1); break;
                case 'ArrowRight': ev.preventDefault(); move(s, 0, 1); break;
                case 'ArrowUp': ev.preventDefault(); move(s, -1, 0); break;
                case 'ArrowDown': ev.preventDefault(); move(s, 1, 0); break;
                default:
            }
        });
        root.addEventListener('pointermove', function (ev) {
            var s = seatFrom(ev.target);
            if (s) { showTip(s, ev.clientX, ev.clientY); } else { hideTip(); }
        });
        root.addEventListener('pointerleave', hideTip);
        root.addEventListener('focusin', function (ev) {
            var s = seatFrom(ev.target);
            if (s) {
                var box = s.el.getBoundingClientRect();
                showTip(s, box.right, box.top);
            }
        });
        root.addEventListener('focusout', hideTip);
    }

    // ------------------------------------------------------------------ live updates

    var stream = new EventSource('/api/events/' + eventId + '/stream');
    stream.addEventListener('seats', function (ev) { applyDelta(JSON.parse(ev.data)); });
    stream.addEventListener('open', function () {
        ui.live.classList.remove('offline');
        ui.live.textContent = 'Live';
        if (wentOffline) {
            wentOffline = false;
            loadSnapshot(); // catch up on anything pushed while disconnected
        }
    });
    stream.addEventListener('error', function () {
        wentOffline = true;
        ui.live.classList.add('offline');
        ui.live.textContent = 'Reconnecting';
    });

    window.setInterval(function () {
        if (heldCount && secondsLeft > 0) {
            secondsLeft -= 1;
            paintClock();
            if (secondsLeft === 0 && !paying) {
                say('err', 'Your hold ran out and the seats went back on sale.');
                refreshCart();
            }
        }
    }, 1000);

    // Belt and braces: a quiet full resync, in case a proxy silently dropped the stream.
    window.setInterval(function () { if (!paying) { loadSnapshot(); } }, 30000);

    loadSnapshot();
})();
