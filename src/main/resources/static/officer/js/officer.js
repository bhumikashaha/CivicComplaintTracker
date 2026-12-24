/* Officer portal scripts: charts, detail map, photo check */
(function () {
    'use strict';

    var STATUS_COLORS = {
        SUBMITTED: '#6b7280', ASSIGNED: '#3b82f6', IN_PROGRESS: '#f97316', RESOLVED: '#16a34a',
        CLOSED: '#1f2937', REJECTED: '#dc2626', REOPENED: '#7c3aed', MERGED: '#9ca3af'
    };

    /* ---------- doughnut chart of complaints by status ---------- */
    window.renderStatusChart = function (canvasId, rows) {
        var canvas = document.getElementById(canvasId);
        if (!canvas || typeof Chart === 'undefined') { return; }
        if (!rows || rows.length === 0) {
            canvas.parentElement.innerHTML = '<p class="text-muted text-center mt-5">No data yet</p>';
            return;
        }
        new Chart(canvas, {
            type: 'doughnut',
            data: {
                labels: rows.map(function (r) { return r.label; }),
                datasets: [{
                    data: rows.map(function (r) { return r.count; }),
                    backgroundColor: rows.map(function (r) { return STATUS_COLORS[r.label] || '#2DD4BF'; })
                }]
            },
            options: { maintainAspectRatio: false, plugins: { legend: { position: 'bottom' } } }
        });
    };

    /* ---------- bar chart of the performance parts (0 to 100) ---------- */
    window.renderMetricsChart = function (canvasId, labels, values) {
        var canvas = document.getElementById(canvasId);
        if (!canvas || typeof Chart === 'undefined') { return; }
        if (!labels || labels.length === 0) {
            canvas.parentElement.innerHTML = '<p class="text-muted text-center mt-5">Not enough data yet</p>';
            return;
        }
        new Chart(canvas, {
            type: 'bar',
            data: {
                labels: labels,
                datasets: [{
                    label: 'Percent',
                    data: values,
                    backgroundColor: ['#0F766E', '#2DD4BF', '#14B8A6', '#5EEAD4']
                }]
            },
            options: {
                maintainAspectRatio: false,
                plugins: { legend: { display: false } },
                scales: { y: { beginAtZero: true, max: 100 } }
            }
        });
    };

    function init() {
        /* ---------- small map on the complaint detail page ---------- */
        var mapDiv = document.getElementById('detailMap');
        if (mapDiv && typeof L !== 'undefined') {
            var lat = parseFloat(mapDiv.getAttribute('data-lat'));
            var lng = parseFloat(mapDiv.getAttribute('data-lng'));
            if (!isNaN(lat) && !isNaN(lng)) {
                var map = L.map(mapDiv).setView([lat, lng], 16);
                L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                    maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'
                }).addTo(map);
                L.marker([lat, lng]).addTo(map);
            }
        }

        /* ---------- resolution photo check (jpg/png, 2 MB) and preview ---------- */
        var photo = document.getElementById('resolutionPhoto');
        if (photo) {
            var error = document.getElementById('resolvePhotoError');
            var preview = document.getElementById('resolvePhotoPreview');
            photo.addEventListener('change', function () {
                error.textContent = '';
                preview.classList.add('d-none');
                var file = photo.files[0];
                if (!file) { return; }
                if (file.type !== 'image/jpeg' && file.type !== 'image/png') {
                    error.textContent = 'Only JPG and PNG photos are allowed.';
                    photo.value = '';
                    return;
                }
                if (file.size > 2 * 1024 * 1024) {
                    error.textContent = 'Photo must be 2 MB or smaller.';
                    photo.value = '';
                    return;
                }
                preview.src = URL.createObjectURL(file);
                preview.classList.remove('d-none');
            });
        }

        /* ---------- merge button: needs at least one checked complaint ---------- */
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

        /* ---------- prevent double submit on the resolve form ---------- */
        var resolveForm = document.getElementById('resolveForm');
        if (resolveForm) {
            var sent = false;
            resolveForm.addEventListener('submit', function (e) {
                if (sent) { e.preventDefault(); return; }
                sent = true;
                setTimeout(function () {
                    resolveForm.querySelectorAll('button[type="submit"]').forEach(function (b) { b.classList.add('disabled'); });
                }, 0);
            });
        }
    }

    if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', init); }
    else { init(); }
})();