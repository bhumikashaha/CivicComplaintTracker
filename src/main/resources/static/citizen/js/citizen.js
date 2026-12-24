/* Citizen portal scripts: status chart, Leaflet map picker, "Analyze with AI", form helpers */
(function () {
    'use strict';

    var csrfToken = (document.querySelector('meta[name="_csrf"]') || {}).content;
    var csrfHeader = (document.querySelector('meta[name="_csrf_header"]') || {}).content;

    var STATUS_COLORS = {
        SUBMITTED: '#6b7280', ASSIGNED: '#3b82f6', IN_PROGRESS: '#f97316', RESOLVED: '#16a34a',
        CLOSED: '#1f2937', REJECTED: '#dc2626', REOPENED: '#7c3aed', MERGED: '#9ca3af'
    };

    /* ------------------------------------------------------------ dashboard chart */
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
                    backgroundColor: rows.map(function (r) { return STATUS_COLORS[r.label] || '#60A5FA'; })
                }]
            },
            options: { maintainAspectRatio: false, plugins: { legend: { position: 'bottom' } } }
        });
    };

    /* ------------------------------------------------------------ small DOM helper (always textContent) */
    function el(tag, className, text) {
        var node = document.createElement(tag);
        if (className) { node.className = className; }
        if (text !== undefined && text !== null) { node.textContent = text; }
        return node;
    }

    function init() {
        var form = document.getElementById('complaintForm');
        if (!form) { return; }

        var description = document.getElementById('description');
        var latInput = document.getElementById('latitude');
        var lngInput = document.getElementById('longitude');
        var wardSelect = document.getElementById('wardId');
        var coordText = document.getElementById('coordText');
        var photoInput = document.getElementById('photo');
        var photoError = document.getElementById('photoError');
        var photoPreview = document.getElementById('photoPreview');

        /* ---------- description counter ---------- */
        var counter = document.getElementById('descCount');
        function updateCount() { counter.textContent = description.value.length; }
        description.addEventListener('input', updateCount);
        updateCount();

        /* ---------- photo check and preview (2 MB, jpg/png) ---------- */
        photoInput.addEventListener('change', function () {
            photoError.textContent = '';
            photoPreview.classList.add('d-none');
            var file = photoInput.files[0];
            if (!file) { return; }
            var okType = file.type === 'image/jpeg' || file.type === 'image/png';
            if (!okType) {
                photoError.textContent = 'Only JPG and PNG photos are allowed.';
                photoInput.value = '';
                return;
            }
            if (file.size > 2 * 1024 * 1024) {
                photoError.textContent = 'Photo must be 2 MB or smaller.';
                photoInput.value = '';
                return;
            }
            photoPreview.src = URL.createObjectURL(file);
            photoPreview.classList.remove('d-none');
        });

        /* ---------- Leaflet map picker ---------- */
        var map = null;
        var marker = null;
        function setPin(lat, lng, pan) {
            latInput.value = lat.toFixed(6);
            lngInput.value = lng.toFixed(6);
            coordText.textContent = 'Pinned: ' + lat.toFixed(5) + ', ' + lng.toFixed(5);
            if (!map) { return; }
            if (marker) { marker.setLatLng([lat, lng]); }
            else { marker = L.marker([lat, lng]).addTo(map); }
            if (pan) { map.setView([lat, lng], 17); }
        }

        if (typeof L !== 'undefined') {
            map = L.map('map').setView([19.9975, 73.7898], 12);   // Nashik
            L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
                maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'
            }).addTo(map);
            map.on('click', function (e) { setPin(e.latlng.lat, e.latlng.lng, false); });

            var oldLat = parseFloat(latInput.value);
            var oldLng = parseFloat(lngInput.value);
            if (!isNaN(oldLat) && !isNaN(oldLng)) { setPin(oldLat, oldLng, true); }
        } else {
            coordText.textContent = 'Map could not be loaded. The ward centre will be used as location.';
        }

        wardSelect.addEventListener('change', function () {
            var opt = wardSelect.options[wardSelect.selectedIndex];
            var lat = parseFloat(opt.getAttribute('data-lat'));
            var lng = parseFloat(opt.getAttribute('data-lng'));
            if (map && !isNaN(lat) && !isNaN(lng) && !marker) { map.setView([lat, lng], 14); }
        });

        document.getElementById('myLocationBtn').addEventListener('click', function () {
            if (!navigator.geolocation) { coordText.textContent = 'Your browser does not support location.'; return; }
            coordText.textContent = 'Finding your location...';
            navigator.geolocation.getCurrentPosition(function (pos) {
                setPin(pos.coords.latitude, pos.coords.longitude, true);
            }, function () {
                coordText.textContent = 'Could not get your location. Please click on the map instead.';
            }, { enableHighAccuracy: true, timeout: 10000 });
        });

        /* ---------- Analyze with AI ---------- */
        var analyzeBtn = document.getElementById('analyzeBtn');
        var aiError = document.getElementById('aiError');
        var aiResult = document.getElementById('aiResult');

        function showError(message) {
            aiError.textContent = message;
            aiError.classList.remove('d-none');
        }

        function renderResult(r) {
            document.getElementById('aiCategory').textContent = r.categoryName || '-';
            document.getElementById('aiDepartment').textContent = r.departmentName || '-';
            document.getElementById('aiReason').textContent = r.priorityReason || '-';
            document.getElementById('aiTitle').textContent = r.shortTitle || '-';

            var pr = document.getElementById('aiPriority');
            pr.textContent = r.priority || '-';
            pr.className = 'badge pr-' + String(r.priority || 'medium').toLowerCase();

            var notice = document.getElementById('aiNotice');
            if (r.notice) { notice.textContent = r.notice; notice.classList.remove('d-none'); }
            else { notice.classList.add('d-none'); }

            var photoRows = document.querySelectorAll('.aiPhotoRow');
            var hasPhoto = !!(photoInput.files && photoInput.files[0]) && r.photoIssueLabel;
            photoRows.forEach(function (row) { row.classList.toggle('d-none', !hasPhoto); });
            document.getElementById('aiPhoto').textContent = r.photoIssueLabel || '-';
            var warn = document.getElementById('aiPhotoWarn');
            if (hasPhoto && r.photoMatchesDescription === false) {
                warn.textContent = r.photoNote || 'The photo may not match your description.';
                warn.classList.remove('d-none');
            } else { warn.classList.add('d-none'); }

            var catSelect = document.getElementById('categoryId');
            if (r.categoryId) { catSelect.value = String(r.categoryId); }

            var box = document.getElementById('aiDuplicatesBox');
            var list = document.getElementById('aiDuplicates');
            list.innerHTML = '';
            if (r.duplicates && r.duplicates.length > 0) {
                r.duplicates.forEach(function (d) {
                    var li = el('li', 'list-group-item');
                    li.appendChild(el('div', 'fw-semibold', d.trackingId + ' - ' + (d.title || '')));
                    li.appendChild(el('div', 'text-muted', d.summary || ''));
                    li.appendChild(el('div', 'text-muted', d.status + ', ' + d.distanceMeters + ' m away'));
                    var link = el('a', '', 'View that complaint');
                    link.href = '/track/' + encodeURIComponent(d.trackingId);
                    link.target = '_blank';
                    link.rel = 'noopener';
                    li.appendChild(link);
                    list.appendChild(li);
                });
                box.classList.remove('d-none');
            } else { box.classList.add('d-none'); }

            aiResult.classList.remove('d-none');
        }

        analyzeBtn.addEventListener('click', function () {
            aiError.classList.add('d-none');
            var text = description.value.trim();
            if (text.length < 15) { showError('Please describe the problem in at least 15 characters first.'); return; }

            var data = new FormData();
            data.append('description', text);
            if (latInput.value) { data.append('latitude', latInput.value); }
            if (lngInput.value) { data.append('longitude', lngInput.value); }
            if (photoInput.files && photoInput.files[0]) { data.append('photo', photoInput.files[0]); }

            var headers = { 'Accept': 'application/json', 'X-Requested-With': 'XMLHttpRequest' };
            if (csrfHeader && csrfToken) { headers[csrfHeader] = csrfToken; }

            analyzeBtn.disabled = true;
            var oldHtml = analyzeBtn.innerHTML;
            analyzeBtn.textContent = 'Analyzing...';

            fetch(analyzeBtn.getAttribute('data-url'), { method: 'POST', headers: headers, body: data, credentials: 'same-origin' })
                .then(function (res) {
                    return res.json().catch(function () { return {}; }).then(function (body) {
                        if (!res.ok) { throw new Error(body.error || 'Analysis failed. Please try again.'); }
                        return body;
                    });
                })
                .then(renderResult)
                .catch(function (err) { showError(err.message); })
                .finally(function () { analyzeBtn.disabled = false; analyzeBtn.innerHTML = oldHtml; });
        });

        /* ---------- prevent double submit ---------- */
        var submitting = false;
        form.addEventListener('submit', function (e) {
            if (submitting) { e.preventDefault(); return; }
            submitting = true;
            setTimeout(function () {
                form.querySelectorAll('button[type="submit"]').forEach(function (b) { b.classList.add('disabled'); });
            }, 0);
        });
    }

    if (document.readyState === 'loading') { document.addEventListener('DOMContentLoaded', init); }
    else { init(); }
})();