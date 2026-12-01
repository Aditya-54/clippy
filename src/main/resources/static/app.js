// ClipStream web client: vanilla JS, no build step.
const $ = (id) => document.getElementById(id);
const ACTIVE = ['QUEUED', 'EXTRACTING_AUDIO', 'TRANSCRIBING', 'ANALYZING', 'RENDERING'];

const state = {
    token: localStorage.getItem('cs_token'),
    name: localStorage.getItem('cs_name'),
    mode: 'login',
    selectedJob: null,
    stream: null,
    file: null,
};

// ---------- API helper ----------
async function api(path, options = {}) {
    const headers = options.headers || {};
    if (state.token) headers.Authorization = `Bearer ${state.token}`;
    if (options.json) {
        headers['Content-Type'] = 'application/json';
        options.body = JSON.stringify(options.json);
    }
    const res = await fetch(path, { ...options, headers });
    if (res.status === 401) { logout(); throw new Error('Session expired, please log in again'); }
    if (!res.ok) {
        const problem = await res.json().catch(() => ({}));
        throw new Error(problem.detail || `Request failed (${res.status})`);
    }
    return res.status === 204 ? null : res.json();
}

const authed = (url) => `${url}${url.includes('?') ? '&' : '?'}access_token=${encodeURIComponent(state.token)}`;
const fmtTime = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;
const pretty = (status) => status.replace('_', ' ').toLowerCase();
const esc = (t) => String(t ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

// ---------- Auth ----------
document.querySelectorAll('.tab').forEach((tab) => tab.addEventListener('click', () => {
    state.mode = tab.dataset.tab;
    document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t === tab));
    $('nameInput').classList.toggle('hidden', state.mode !== 'register');
    $('authSubmit').textContent = state.mode === 'register' ? 'Create account' : 'Log in';
    $('authError').textContent = '';
}));

$('authForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('authError').textContent = '';
    const body = { email: $('emailInput').value, password: $('passwordInput').value };
    if (state.mode === 'register') body.name = $('nameInput').value || 'Creator';
    try {
        const res = await api(`/api/auth/${state.mode}`, { method: 'POST', json: body });
        state.token = res.token;
        state.name = res.name;
        localStorage.setItem('cs_token', res.token);
        localStorage.setItem('cs_name', res.name);
        showApp();
    } catch (err) {
        $('authError').textContent = err.message;
    }
});

function logout() {
    localStorage.removeItem('cs_token');
    localStorage.removeItem('cs_name');
    state.token = null;
    closeStream();
    $('appView').classList.add('hidden');
    $('userBox').classList.add('hidden');
    $('authView').classList.remove('hidden');
}
$('logoutBtn').addEventListener('click', logout);

function showApp() {
    $('authView').classList.add('hidden');
    $('appView').classList.remove('hidden');
    $('userBox').classList.remove('hidden');
    $('userName').textContent = state.name;
    loadJobs();
}

// ---------- Upload ----------
const dropZone = $('dropZone');
dropZone.addEventListener('dragover', (e) => { e.preventDefault(); dropZone.classList.add('over'); });
dropZone.addEventListener('dragleave', () => dropZone.classList.remove('over'));
dropZone.addEventListener('drop', (e) => {
    e.preventDefault();
    dropZone.classList.remove('over');
    if (e.dataTransfer.files[0]) pickFile(e.dataTransfer.files[0]);
});
$('fileInput').addEventListener('change', (e) => e.target.files[0] && pickFile(e.target.files[0]));

function pickFile(file) {
    state.file = file;
    $('dropText').textContent = `${file.name} · ${(file.size / 1048576).toFixed(1)} MB`;
}

$('uploadForm').addEventListener('submit', (e) => {
    e.preventDefault();
    $('uploadError').textContent = '';
    if (!state.file) { $('uploadError').textContent = 'Choose a video first'; return; }

    const form = new FormData();
    form.append('file', state.file);
    const params = new URLSearchParams({ clipCount: $('clipCountInput').value });
    if ($('titleInput').value.trim()) params.set('title', $('titleInput').value.trim());

    // XHR (not fetch) because it reports upload progress
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `/api/jobs?${params}`);
    xhr.setRequestHeader('Authorization', `Bearer ${state.token}`);
    const bar = $('uploadProgress');
    bar.classList.remove('hidden');
    $('uploadBtn').disabled = true;
    xhr.upload.onprogress = (ev) => {
        if (ev.lengthComputable) bar.firstElementChild.style.width = `${(ev.loaded / ev.total) * 100}%`;
    };
    xhr.onloadend = () => {
        $('uploadBtn').disabled = false;
        bar.classList.add('hidden');
        bar.firstElementChild.style.width = '0';
        let body = {};
        try { body = JSON.parse(xhr.responseText); } catch { /* empty */ }
        if (xhr.status >= 200 && xhr.status < 300) {
            state.file = null;
            $('uploadForm').reset();
            $('dropText').innerHTML = 'Drop a video here or <u>browse</u>';
            if (body.deduplicated) $('uploadError').textContent = 'You already uploaded this video; opening the existing job.';
            loadJobs().then(() => selectJob(body.job.id));
        } else {
            $('uploadError').textContent = body.detail || `Upload failed (${xhr.status})`;
        }
    };
    xhr.send(form);
});

// ---------- Jobs ----------
async function loadJobs() {
    try {
        const jobs = await api('/api/jobs');
        $('noJobs').classList.toggle('hidden', jobs.length > 0);
        $('jobList').innerHTML = jobs.map((j) => `
            <li data-id="${j.id}" class="${j.id === state.selectedJob ? 'selected' : ''}">
                <span class="job-title">${esc(j.title)}</span>
                <span><span class="badge ${badgeClass(j.status)}">${pretty(j.status)}</span>
                <span class="muted"> · ${j.durationSeconds ? fmtTime(j.durationSeconds) : ''}</span></span>
            </li>`).join('');
        document.querySelectorAll('#jobList li').forEach((li) =>
            li.addEventListener('click', () => selectJob(Number(li.dataset.id))));
    } catch (err) {
        $('uploadError').textContent = err.message;
    }
}

const badgeClass = (status) => (ACTIVE.includes(status) ? 'active' : status);

async function selectJob(id) {
    state.selectedJob = id;
    document.querySelectorAll('#jobList li').forEach((li) =>
        li.classList.toggle('selected', Number(li.dataset.id) === id));
    closeStream();
    const detail = await api(`/api/jobs/${id}`);
    renderDetail(detail);
    if (ACTIVE.includes(detail.job.status)) openStream(id);
}

function renderDetail({ job, clips }) {
    const active = ACTIVE.includes(job.status);
    const canRetry = job.status === 'FAILED' || job.status === 'CANCELLED';
    $('jobDetail').innerHTML = `
        <div class="detail-head">
            <div>
                <h2>${esc(job.title)}</h2>
                <span class="badge ${badgeClass(job.status)}" id="jobBadge">${pretty(job.status)}</span>
            </div>
            <div class="actions">
                ${active ? '<button class="danger" id="cancelBtn">Cancel</button>' : ''}
                ${canRetry ? '<button id="retryBtn">Retry</button>' : ''}
                ${!active ? '<button class="ghost" id="deleteBtn">Delete</button>' : ''}
            </div>
        </div>
        <p class="stage" id="stageText">${esc(job.stageMessage || '')}</p>
        <div class="bar"><div id="jobBar" style="width:${job.progress}%"></div></div>
        ${job.error ? `<p class="error">${esc(job.error)}</p>` : ''}
        <div class="clips">${clips.map((c) => clipCard(job.id, c)).join('')}</div>`;

    $('cancelBtn')?.addEventListener('click', () => jobAction(job.id, 'cancel'));
    $('retryBtn')?.addEventListener('click', () => jobAction(job.id, 'retry'));
    $('deleteBtn')?.addEventListener('click', async () => {
        if (!confirm('Delete this job and its clips?')) return;
        await api(`/api/jobs/${job.id}`, { method: 'DELETE' });
        state.selectedJob = null;
        $('jobDetail').innerHTML = '<p class="muted">Job deleted.</p>';
        loadJobs();
    });
}

function clipCard(jobId, c) {
    const src = authed(`/api/jobs/${jobId}/clips/${c.id}/file`);
    return `
        <div class="clip">
            ${c.ready ? `<video src="${src}" controls preload="metadata"></video>` : '<div class="pending">Rendering…</div>'}
            <div class="meta">
                <strong>#${c.rank} ${esc(c.title)}</strong>
                <span class="muted">${fmtTime(c.startSeconds)}–${fmtTime(c.endSeconds)} · score ${c.score.toFixed(2)}</span>
                ${c.ready ? `<a href="${src}&download=true">Download MP4</a>` : ''}
            </div>
        </div>`;
}

async function jobAction(id, action) {
    try {
        await api(`/api/jobs/${id}/${action}`, { method: 'POST' });
        await loadJobs();
        selectJob(id);
    } catch (err) {
        alert(err.message);
    }
}

// ---------- Live progress over Server-Sent Events ----------
function openStream(id) {
    const es = new EventSource(authed(`/api/jobs/${id}/stream`));
    state.stream = es;
    es.addEventListener('progress', (ev) => {
        const p = JSON.parse(ev.data);
        if (state.selectedJob !== p.jobId) return;
        const bar = $('jobBar');
        if (bar) bar.style.width = `${p.progress}%`;
        if ($('stageText')) $('stageText').textContent = p.message || '';
        if ($('jobBadge')) {
            $('jobBadge').textContent = pretty(p.status);
            $('jobBadge').className = `badge ${badgeClass(p.status)}`;
        }
        if (!ACTIVE.includes(p.status) || p.status === 'RENDERING') {
            // refresh clip list as clips finish, and the full view at the end
            api(`/api/jobs/${id}`).then(renderDetail).catch(() => {});
        }
        if (!ACTIVE.includes(p.status)) { closeStream(); loadJobs(); }
    });
    es.onerror = () => { /* the browser reconnects automatically */ };
}

function closeStream() {
    if (state.stream) { state.stream.close(); state.stream = null; }
}

if (state.token) showApp();
