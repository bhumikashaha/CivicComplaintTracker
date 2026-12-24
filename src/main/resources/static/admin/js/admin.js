/* Admin portal scripts: charts, confirmation modal, add/edit modals, detail map, heatmap */
(function () {
    'use strict';

    var PALETTE = ['#312E81', '#4F46E5', '#818CF8', '#A5B4FC', '#6366F1', '#7C83FD', '#C7D2FE', '#1E1B4B', '#9CA3FF'];
    var STATUS_COLORS = {
        SUBMITTED: '#6b7280', ASSIGNED: '#3b82f6', IN_PROGRESS: '#f97316', RESOLVED: '#16a34a',
        CLOSED: '#1f2937', REJECTED: '#dc2626', REOPENED: '#7c3aed', MERGED: '#9ca3af'
    };
    var PRIORITY_COLORS = { Urgent: '#dc2626', High: '#f97316', Medium: '#facc15', Low: '#16a34a' };

    function showEmpty(canvas) {
        canvas.parentElement.innerHTML = '<p class="text-muted text-center mt-5">No data yet</p>';
    }

    function labelsOf(rows) { return rows.map(function (r) { return r.label; }); }
    function countsOf(rows) { return rows.map(function (r) { return r.count; }); }

    /* ---------- charts ---------- */
    window.renderDoughnut = function (canvasId, rows) {
        var canvas = document.getElementById(canvasId);
        if (!canvas || typeof Chart === 'undefined') { return; }
        if (!rows || rows.length === 0) { showEmpty(canvas); return; }
        new Chart(canvas, {
            type: 'doughnut',
            data: {
                labels: labelsOf(rows),
                datasets: [{
                    data: countsOf(rows),
                    backgroundColor: rows.map(function (r, i) {
                        return STATUS_COLORS[r.label] || PRIORITY_COLORS[r.label] || PALETTE[i % PALETTE.length];
                    })
                }]
            },
            options: { maintainAspectRatio: false, plugins: { legend: { position: 'bottom' } } }
        });
    };

    window.renderBars = function (canvasId, rows, label, horizontal) {
        var canvas = document.getElementById(canvasId);
        if (!canvas || typeof Chart === 'undefined') { return; }
        if (!rows || rows.length === 0) { showEmpty(canvas); return; }
        var valueAxis = { beginAtZero: true, ticks: { precision: 0 } };
        new Chart(canvas, {
            type: 'bar',
            data: {
                labels: labelsOf(rows),
                datasets: [{
                    label: label || 'Count',
                    data: countsOf(rows),
                    backgroundColor: rows.map(function (r, i) { return PALETTE[i % PALETTE.length]; })
                }]
            },
            options: {
                maintainAspectRatio: false,
                indexAxis: horizontal ? 'y' : 'x',
                plugins: { legend: { display: false } },
                scales: horizontal ? { x: valueAxis } : { y: valueAxis }
            }
        });
    };

    window.renderLine = function (canvasId, rows, label) {
        var canvas = document.getElementById(canvasId);
        if (!canvas || typeof Chart === 'undefined') { return; }
        if (!rows || rows.length === 0) { showEmpty(canvas); return; }
        new Chart(canvas, {
            type: 'line',
            data: {
                labels: labelsOf(rows),
                datasets: [{
                    label: label || 'Count',
                    data: countsOf(rows),
                    borderColor: '#312E81',
                    backgroundColor: 'rgba(129,140,248,.25)',
                    fill: true,
                    tension: 0.3
                }]
            },
            options: {
                maintainAspectRatio: false,
                plugins: { legend: { display: false } },
                scales: { y: { beginAtZero: true, ticks: { precision: 0 } } }
            }
        });
    };

    /* ---------- small DOM helper (always textContent) ---------- */
    function el(tag, className, text) {
        var node = document.createElement(tag);
        if (className) { node.className = className; }
        if (text !== undefined && text !== null) { node.textContent = text; }
        return node;
    }

    /* ---------- heatmap ---------- */
    function initHeatmap() {
        var mapDiv = document.getElementById('heatMap');
        if (!mapDiv || typeof L === 'undefined') { return; }

        var map = L.map(mapDiv).setView([19.9975, 73.7898], 12);   // Nashik
        L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
            maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'
        }).addTo(map);

        var heatLayer = null;
        var markerLayer = L.layerGroup();
        var showMarkers = document.getElementById('showMarkers');
        var countText = document.getElementById('heatCount');
        var url = mapDiv.getAttribute('data-url');

        function popupFor(p) {
            var box = el('div');
            box.appendChild(el('strong', '', p.trackingId));
            box.appendChild(el('div', '', p.title));
            box.appendChild(el('div', '', p.category + ' | ' + p.priority));
            box.appendChild(el('div', '', p.status + ' | ' + p.ward));
            var link = el('a', '', 'Open complaint');
            link.href = '/admin/complaints/' + encodeURIComponent(p.id);
            box.appendChild(link);
            return box;
        }

        function applyMarkers() {
            if (showMarkers && showMarkers.checked) { markerLayer.addTo(map); }
            else { map.removeLayer(markerLayer); }
        }

        function render(points) {
            if (heatLayer) { map.removeLayer(heatLayer); heatLayer = null; }
            markerLayer.clearLayers();
            countText.textContent = points.length + ' complaint(s) on the map';
            if (points.length === 0) { return; }

            var heatData = points.map(function (p) { return [p.lat, p.lng, p.weight]; });
            if (typeof L.heatLayer === 'function') {
                heatLayer = L.heatLayer(heatData, { radius: 28, blur: 20, maxZoom: 17 }).addTo(map);
            }
            points.forEach(function (p) {
                L.circleMarker([p.lat, p.lng], { radius: 6, color: '#312E81', fillColor: '#818CF8', fillOpacity: 0.85 })
                    .bindPopup(popupFor(p)).addTo(markerLayer);
            });
            map.fitBounds(heatData.map(function (d) { return [d[0], d[1]]; }), { maxZoom: 15, padding: [30, 30] });
            applyMarkers();
        }

        function load() {
            var params = new URLSearchParams();
            ['categoryId', 'status', 'from', 'to'].forEach(function (name) {
                var field = document.getElementById('hf_' + name);
                if (field && field.value) { params.append(name, field.value); }
            });
            countText.textContent = 'Loading...';
            fetch(url + '?' + params.toString(), {
                headers: { 'Accept': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
                credentials: 'same-origin'
            })
                .then(function (res) {
                    if (!res.ok) { throw new Error('Could not load heatmap data'); }
                    return res.json();
                })
                .then(render)
                .catch(function (err) { countText.textContent = err.message; });
        }

        document.getElementById('heatApply').addEventListener('click', load);
        if (showMarkers) { showMarkers.addEventListener('change', applyMarkers); }
        load();
    }

    function init() {
        /* ---------- reusable confirmation modal ---------- */
        var confirmEl = document.getElementById('confirmModal');
        if (confirmEl && typeof bootstrap !== 'undefined') {
            var confirmForm = document.getElementById('confirmForm');
            document.querySelectorAll('[data-confirm-action]').forEach(function (btn) {
                btn.addEventListener('click', function () {
                    confirmForm.setAttribute('action', btn.getAttribute('data-confirm-action'));
                    document.getElementById('confirmTitle').textContent = btn.getAttribute('data-confirm-title') || 'Are you sure?';
                    document.getElementById('confirmMessage').textContent = btn.getAttribute('data-confirm-message') || 'Are you sure?';
                    document.getElementById('confirmOk').textContent = btn.getAttribute('data-confirm-label') || 'Yes, continue';
                    bootstrap.Modal.getOrCreateInstance(confirmEl).show();
                });
            });
        }

        /* ---------- add / edit modals (department, ward, category) ---------- */
        document.querySelectorAll('.entity-modal').forEach(function (modal) {
            modal.addEventListener('show.bs.modal', function (event) {
                var trigger = event.relatedTarget;
                var data = trigger ? trigger.dataset : {};
                modal.querySelectorAll('[data-field]').forEach(function (input) {
                    var key = input.getAttribute('data-field');
                    input.value = data[key] !== undefined ? data[key] : '';
                });
                var title = modal.querySelector('.modal-title');
                if (title) {
                    title.textContent = data.id ? title.getAttribute('data-edit') : title.getAttribute('data-add');
                }
            });
        });

        /* ---------- merge button needs at least one checked complaint ---------- */
        var mergeBtn = document.getElementById('mergeBtn');
        if (mergeBtn) {
            mergeBtn.addEventListener('click', function (e) {
                var checked = document.querySelectorAll('#mergeForm input[name="duplicateIds"]:checked');
                if (checked.length === 0) {
                    e.preventDefault();
                    e.stopPropagation();
                    alert('Please select at least one complaint to merge.');
                }
            });
        }

        /* ---------- small map on the complaint detail page ---------- */
        var detailMap = document.getElementById('detailMap');
        if (detailMap && typeof L !== 'undefined') {
            var lat = parseFloat(detailMap.getAttribute('data-lat'));
            var lng = parseFloat(detailMap.getAttribute('data-lng'));
            if (!isNaN(lat) && !isNaN(lng)) {
                var map = L.map(detailMap).setView([lat, lng], 16);
                L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                    maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'
                }).addTo(map);
                L.marker([lat, lng]).addTo(map);
            }
        }

        /* ---------- AI summary: stop double clicks ---------- */
        var generateBtn = document.getElementById('generateBtn');
        if (generateBtn) {
            generateBtn.form.addEventListener('submit', function () {
                generateBtn.classList.add('disabled');
                generateBtn.textContent = 'Generating... please wait';
            });
        }

        initHeatmap();
    }

    if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', init); }
    else { init(); }
})();