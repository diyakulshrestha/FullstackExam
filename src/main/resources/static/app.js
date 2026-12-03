const state = {
  route: window.location.pathname.startsWith('/u/') ? 'public' : 'creator',
  publicSlug: window.location.pathname.startsWith('/u/')
    ? decodeURIComponent(window.location.pathname.replace(/^\/u\//, '').split('/')[0])
    : null,
  tab: 'creator', // 'creator' | 'admin'
  templates: [],
  portfolios: [],
  activePortfolio: null,
  publicPortfolio: null,
  publicError: null,
  adminOverview: null,
  job: { running: false, progress: 0, events: [], error: null },
  selectedTemplateId: 'minimal-editorial',
  toast: null,
  showCustomForm: false
};

function showToast(msg) {
  state.toast = msg;
  render();
  setTimeout(() => {
    if (state.toast === msg) {
      state.toast = null;
      render();
    }
  }, 3200);
}

async function api(url, options = {}) {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options
  });
  if (!res.ok) {
    let message = `HTTP ${res.status}`;
    try {
      const err = await res.json();
      if (err.message) message = err.message;
    } catch (_) {}
    throw new Error(message);
  }
  const ct = res.headers.get('content-type') || '';
  return ct.includes('application/json') ? res.json() : res.text();
}

async function bootstrap() {
  try {
    state.templates = await api('/api/templates');
  } catch (_) {}

  if (state.route === 'public' && state.publicSlug) {
    await loadPublicPortfolio(state.publicSlug);
  } else {
    await loadCreatorData();
  }
  render();
}

async function loadPublicPortfolio(slug) {
  try {
    const preview = new URLSearchParams(window.location.search).get('preview') === 'true';
    state.publicPortfolio = await api(`/api/public/portfolios/${encodeURIComponent(slug)}${preview ? '?preview=true' : ''}`);
    state.publicError = null;
  } catch (e) {
    state.publicPortfolio = null;
    state.publicError = e.message;
  }
}

async function loadCreatorData() {
  try {
    state.portfolios = await api('/api/portfolios');
    if (!state.activePortfolio && state.portfolios.length > 0) {
      state.activePortfolio = state.portfolios[0];
    } else if (state.activePortfolio) {
      const match = state.portfolios.find(p => p.id === state.activePortfolio.id);
      if (match) state.activePortfolio = match;
    }
  } catch (_) {}
}

async function loadAdminData() {
  try {
    state.adminOverview = await api('/api/admin/overview');
  } catch (e) {
    showToast(e.message);
  }
  render();
}

function startGeneration(username, forceRefresh = false) {
  if (!username || !username.trim()) {
    showToast('Please enter a GitHub username');
    return;
  }
  state.job = { running: true, progress: 5, events: [], error: null };
  render();

  api('/api/portfolios/generate', {
    method: 'POST',
    body: JSON.stringify({
      username: username.trim(),
      templateId: state.selectedTemplateId,
      forceRefresh
    })
  }).then(res => {
    const es = new EventSource(`/api/jobs/${res.jobId}/events`);
    const handleEvent = (ev) => {
      const data = JSON.parse(ev.data);
      state.job.progress = data.progress;
      state.job.events.push(data);
      if (data.stage === 'completed') {
        state.job.running = false;
        es.close();
        api(`/api/portfolios/${data.data.portfolioId}`).then(p => {
          state.activePortfolio = p;
          loadCreatorData().then(render);
          showToast(data.data.cacheHit
            ? 'Resynced from Caffeine cache — manual edits preserved!'
            : 'Portfolio generated!');
        });
      } else if (data.stage === 'failed') {
        state.job.running = false;
        state.job.error = data.message;
        es.close();
      }
      render();
    };
    ['started', 'fetching', 'ranking', 'generating_copy', 'saving', 'completed', 'failed']
      .forEach(evt => es.addEventListener(evt, handleEvent));
    es.onerror = () => {
      if (state.job.running) {
        state.job.running = false;
        es.close();
        render();
      }
    };
  }).catch(e => {
    state.job.running = false;
    state.job.error = e.message;
    render();
  });
}

async function savePortfolioPatch(patch) {
  if (!state.activePortfolio) return;
  try {
    state.activePortfolio = await api(`/api/portfolios/${state.activePortfolio.id}`, {
      method: 'PATCH',
      body: JSON.stringify(patch)
    });
    await loadCreatorData();
    showToast('Portfolio updated');
    render();
  } catch (e) {
    showToast(e.message);
  }
}

async function saveProjectPatch(projectId, patch) {
  if (!state.activePortfolio) return;
  try {
    state.activePortfolio = await api(`/api/portfolios/${state.activePortfolio.id}/projects/${projectId}`, {
      method: 'PATCH',
      body: JSON.stringify(patch)
    });
    showToast('Project updated (edit protected on resync)');
    render();
  } catch (e) {
    showToast(e.message);
  }
}

async function moveProject(projectId, direction) {
  const projects = [...state.activePortfolio.projects];
  const idx = projects.findIndex(p => p.id === projectId);
  const target = idx + direction;
  if (idx < 0 || target < 0 || target >= projects.length) return;
  [projects[idx], projects[target]] = [projects[target], projects[idx]];
  try {
    state.activePortfolio = await api(`/api/portfolios/${state.activePortfolio.id}/projects/reorder`, {
      method: 'PUT',
      body: JSON.stringify({ projectIds: projects.map(p => p.id) })
    });
    showToast('Project order saved');
    render();
  } catch (e) {
    showToast(e.message);
  }
}

async function addCustomProject(form) {
  try {
    state.activePortfolio = await api(`/api/portfolios/${state.activePortfolio.id}/projects`, {
      method: 'POST',
      body: JSON.stringify(form)
    });
    state.showCustomForm = false;
    showToast('Custom project added');
    render();
  } catch (e) {
    showToast(e.message);
  }
}

async function deleteCustomProject(projectId) {
  try {
    state.activePortfolio = await api(`/api/portfolios/${state.activePortfolio.id}/projects/${projectId}`, {
      method: 'DELETE'
    });
    showToast('Custom project removed');
    render();
  } catch (e) {
    showToast(e.message);
  }
}

function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function renderPortfolioPreview(p, isVisitorView = false) {
  const tplId = p.template?.id || 'minimal-editorial';
  const visibleProjects = (p.projects || []).filter(pr => !pr.hidden);
  const langs = Object.entries(p.aggregatedLanguages || {})
    .sort((a, b) => b[1] - a[1])
    .slice(0, 6);
  const totalBytes = langs.reduce((acc, [, v]) => acc + v, 0) || 1;
  const resumeHref = `/u/${encodeURIComponent(p.slug)}/resume.pdf${isVisitorView ? '' : '?preview=true'}`;

  return `
    <div class="preview-shell tpl-${esc(tplId)}">
      <div class="pf-header">
        <div style="display:flex;align-items:center;gap:14px;">
          ${p.user.avatarUrl ? `<img class="pf-avatar" src="${esc(p.user.avatarUrl)}" alt="${esc(p.user.githubUsername)}" />` : ''}
          <div>
            <h1 class="pf-name">${esc(p.user.displayName || p.user.githubUsername)}</h1>
            <div class="muted-pf mono" style="font-size:0.85rem;">
              @${esc(p.user.githubUsername)}
              ${p.user.location ? ` · ${esc(p.user.location)}` : ''}
              ${p.user.company ? ` · ${esc(p.user.company)}` : ''}
            </div>
          </div>
        </div>
        <div style="display:flex;gap:8px;flex-wrap:wrap;">
          <a class="btn btn-primary btn-sm" href="${resumeHref}" target="_blank">Download 1-Page Résumé (PDF)</a>
          <a class="btn btn-sm" href="https://github.com/${esc(p.user.githubUsername)}" target="_blank">GitHub ↗</a>
        </div>
      </div>

      <p style="font-size:1.05rem;font-weight:600;margin:0 0 8px;">${esc(p.headline)}</p>
      <p class="muted-pf" style="margin:0 0 14px;">${esc(p.summary)}</p>

      ${langs.length ? `
        <div class="lang-bars">
          ${langs.map(([name, bytes]) => {
            const pct = Math.max(1, Math.round((bytes / totalBytes) * 100));
            return `<span class="lang-chip">${esc(name)} · ${pct}%</span>`;
          }).join('')}
        </div>
      ` : ''}

      <h3 style="font-size:0.9rem;text-transform:uppercase;letter-spacing:0.06em;margin:18px 0 12px;">
        Featured Projects (${visibleProjects.length})
      </h3>

      <div class="pf-grid">
        ${visibleProjects.map(pr => `
          <div class="pf-card">
            <div style="display:flex;justify-content:space-between;align-items:start;gap:8px;margin-bottom:6px;">
              <strong style="font-size:1.02rem;">${esc(pr.title)}</strong>
              <span class="mono" style="font-size:0.75rem;">
                ${pr.customProject ? 'CUSTOM' : `★ ${pr.stars} · ⑂ ${pr.forks}`}
              </span>
            </div>
            <p class="muted-pf" style="font-size:0.86rem;margin:0 0 8px;">
              ${esc(pr.aiHighlights || pr.description)}
            </p>
            <div style="display:flex;justify-content:space-between;align-items:center;font-size:0.75rem;flex-wrap:wrap;gap:6px;">
              <span>${esc(pr.primaryLanguage || 'Engineering')} ${!pr.customProject ? `· Score ${pr.score}/100` : ''}</span>
              ${pr.repoUrl ? `<a href="${esc(pr.repoUrl)}" target="_blank">Repository ↗</a>` : ''}
            </div>
          </div>
        `).join('')}
      </div>
    </div>
  `;
}

function renderCreatorStudio() {
  const p = state.activePortfolio;
  return `
    <div class="card hero-card">
      <div>
        <h1 class="h1">GitHub Portfolio & One-Page Résumé Generator</h1>
        <p class="muted">
          Fetch paginated public repos, languages & READMEs, rank the top 6 with a transparent score,
          stream progress via SSE, customize in the live editor, and export a 1-page PDFBox résumé.
        </p>
        <div class="form-row">
          <input id="gh-username" type="text" placeholder="Enter GitHub username (e.g. torvalds, gaearon, or demo)" style="flex:1;min-width:220px;" />
          <button class="btn btn-primary" id="btn-generate" ${state.job.running ? 'disabled' : ''}>
            ${state.job.running ? 'Generating...' : 'Generate Portfolio'}
          </button>
          <button class="btn" id="btn-demo" ${state.job.running ? 'disabled' : ''}>Try @demo</button>
        </div>
        <div style="margin-top:12px;">
          <label>Starting Template (3 original themes)</label>
          <div class="template-picker">
            ${state.templates.map(t => `
              <button type="button" class="tpl-card ${state.selectedTemplateId === t.id ? 'selected' : ''}" data-select-tpl="${esc(t.id)}">
                <div style="display:flex;align-items:center;gap:6px;font-weight:600;font-size:0.85rem;">
                  <span style="width:10px;height:10px;border-radius:50%;background:${esc(t.accentColor)};display:inline-block;"></span>
                  ${esc(t.name)}
                </div>
                <div class="muted" style="font-size:0.75rem;margin-top:3px;">${esc(t.previewTagline)}</div>
              </button>
            `).join('')}
          </div>
        </div>
      </div>

      <div class="progress-box">
        <div style="display:flex;justify-content:space-between;align-items:center;">
          <span>SSE Job Stream</span>
          <span>${state.job.progress}%</span>
        </div>
        <div class="progress-bar-track">
          <div class="progress-bar-fill" style="width:${state.job.progress}%"></div>
        </div>
        <div class="event-log">
          ${state.job.events.length === 0
            ? '<span style="color:#94a3b8;">Waiting for generation job...</span>'
            : state.job.events.map(ev => `
              <div>
                <span style="color:#38bdf8;">[${esc(ev.stage)}]</span> ${esc(ev.message)}
              </div>
            `).join('')}
          ${state.job.error ? `<div style="color:#f87171;">Error: ${esc(state.job.error)}</div>` : ''}
        </div>
      </div>
    </div>

    ${state.portfolios.length > 0 ? `
      <div style="display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:16px;flex-wrap:wrap;">
        <div style="display:flex;align-items:center;gap:10px;">
          <label style="margin:0;">Active Portfolio:</label>
          <select id="portfolio-switcher" style="width:auto;min-width:220px;">
            ${state.portfolios.map(item => `
              <option value="${item.id}" ${p && p.id === item.id ? 'selected' : ''}>
                @${esc(item.user.githubUsername)} (/u/${esc(item.slug)}) ${item.published ? '· Published' : '· Draft'}
              </option>
            `).join('')}
          </select>
        </div>
        ${p ? `
          <div style="display:flex;gap:8px;flex-wrap:wrap;">
            <button class="btn" id="btn-resync-cached" ${state.job.running ? 'disabled' : ''}>
              Resync (Use Cache & Preserve Edits)
            </button>
            <button class="btn" id="btn-resync-fresh" ${state.job.running ? 'disabled' : ''}>
              Force Refresh GitHub
            </button>
            <a class="btn btn-primary" href="/u/${encodeURIComponent(p.slug)}/resume.pdf?preview=true" target="_blank">
              Download Résumé PDF
            </a>
            ${p.published ? `<a class="btn btn-success" href="/u/${encodeURIComponent(p.slug)}" target="_blank">Open Public /u/${esc(p.slug)} ↗</a>` : ''}
          </div>
        ` : ''}
      </div>
    ` : ''}

    ${p ? `
      <div class="studio-grid">
        <div class="card">
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:14px;">
            <h2 class="h2" style="margin:0;">Live Editor</h2>
            <span class="pill ${p.published ? 'pill-published' : 'pill-draft'}">
              ${p.published ? 'Published' : 'Draft'}
            </span>
          </div>

          <div class="field-group">
            <label>Unique Public Slug (/u/slug) ${(p.editedFields || []).includes('slug') ? '<span class="pill pill-edited">Edited</span>' : ''}</label>
            <div style="display:flex;gap:8px;">
              <input id="ed-slug" type="text" value="${esc(p.slug)}" />
              <button class="btn btn-sm" id="btn-save-slug">Save Slug</button>
            </div>
          </div>

          <div class="field-group">
            <label>Template & Publish Controls</label>
            <div style="display:flex;gap:8px;align-items:center;">
              <select id="ed-template">
                ${state.templates.map(t => `<option value="${esc(t.id)}" ${p.template.id === t.id ? 'selected' : ''}>${esc(t.name)}</option>`).join('')}
              </select>
              <button class="btn ${p.published ? 'btn-danger' : 'btn-success'}" id="btn-toggle-publish">
                ${p.published ? 'Unpublish' : 'Publish'}
              </button>
            </div>
          </div>

          <div class="field-group">
            <label>Headline ${(p.editedFields || []).includes('headline') ? '<span class="pill pill-edited">Protected</span>' : ''}</label>
            <input id="ed-headline" type="text" value="${esc(p.headline)}" />
          </div>

          <div class="field-group">
            <label>Summary ${(p.editedFields || []).includes('summary') ? '<span class="pill pill-edited">Protected</span>' : ''}</label>
            <textarea id="ed-summary">${esc(p.summary)}</textarea>
          </div>

          <button class="btn btn-primary btn-sm" id="btn-save-copy" style="margin-bottom:18px;">
            Save Headline & Summary
          </button>

          <hr style="border:none;border-top:1px solid var(--border);margin:14px 0;" />

          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;">
            <h3 style="margin:0;font-size:1rem;">Projects (${p.projects.length})</h3>
            <button class="btn btn-sm" id="btn-toggle-custom">+ Add Custom Project</button>
          </div>

          ${state.showCustomForm ? `
            <div class="project-editor-card" style="background:#f8fafc;">
              <div class="field-group"><label>Title</label><input id="cp-title" type="text" placeholder="Project title" /></div>
              <div class="field-group"><label>Highlights / Description</label><textarea id="cp-desc" placeholder="What you built and its impact"></textarea></div>
              <div class="form-row" style="margin-top:0;">
                <input id="cp-lang" type="text" placeholder="Language (e.g. Java)" style="flex:1;" />
                <input id="cp-url" type="url" placeholder="https://github.com/..." style="flex:2;" />
              </div>
              <div style="display:flex;gap:8px;margin-top:10px;">
                <button class="btn btn-primary btn-sm" id="btn-add-custom">Add Project</button>
                <button class="btn btn-sm" id="btn-cancel-custom">Cancel</button>
              </div>
            </div>
          ` : ''}

          ${p.projects.map((pr, idx) => `
            <div class="project-editor-card ${pr.hidden ? 'is-hidden' : ''}">
              <div class="project-editor-head">
                <div>
                  <strong>${esc(pr.title)}</strong>
                  ${pr.customProject ? '<span class="pill">Custom</span>' : `<span class="pill pill-score">Score ${pr.score}</span>`}
                  ${(pr.editedFields || []).length ? `<span class="pill pill-edited">${pr.editedFields.length} edited</span>` : ''}
                </div>
                <div style="display:flex;gap:4px;">
                  <button class="btn btn-sm" data-move-up="${pr.id}" ${idx === 0 ? 'disabled' : ''}>↑</button>
                  <button class="btn btn-sm" data-move-down="${pr.id}" ${idx === p.projects.length - 1 ? 'disabled' : ''}>↓</button>
                  <button class="btn btn-sm" data-toggle-hide="${pr.id}" data-hidden="${pr.hidden}">
                    ${pr.hidden ? 'Show' : 'Hide'}
                  </button>
                  ${pr.customProject ? `<button class="btn btn-danger btn-sm" data-del-custom="${pr.id}">✕</button>` : ''}
                </div>
              </div>
              <div class="field-group" style="margin-bottom:8px;">
                <input type="text" data-proj-title="${pr.id}" value="${esc(pr.title)}" />
              </div>
              <div class="field-group" style="margin-bottom:8px;">
                <textarea data-proj-highlights="${pr.id}" style="min-height:58px;">${esc(pr.aiHighlights || pr.description)}</textarea>
              </div>
              <div style="display:flex;justify-content:space-between;align-items:center;">
                <span class="muted" style="font-size:0.74rem;">
                  ${pr.customProject ? 'Custom project' : `Stars: ${pr.stars} · Forks: ${pr.forks} · Lang: ${esc(pr.primaryLanguage || 'N/A')}`}
                </span>
                <button class="btn btn-sm" data-save-proj="${pr.id}">Save Project</button>
              </div>
            </div>
          `).join('')}
        </div>

        <div>
          <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;">
            <span class="muted">Live Preview — <strong>${esc(p.template.name)}</strong></span>
            <span class="muted mono" style="font-size:0.78rem;">AI: ${esc(p.aiSource)} · Snapshot #${p.lastSnapshotId || '-'}</span>
          </div>
          ${renderPortfolioPreview(p, false)}
        </div>
      </div>
    ` : '<div class="card muted">Enter a GitHub username above or click <strong>Try @demo</strong> to generate your first portfolio.</div>'}
  `;
}

function renderAdminConsole() {
  const ov = state.adminOverview;
  if (!ov) return '<div class="card">Loading admin telemetry...</div>';
  return `
    <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:16px;margin-bottom:20px;">
      <div class="card">
        <div class="muted">Total Portfolios</div>
        <div style="font-size:1.8rem;font-weight:700;">${ov.totalPortfolios}</div>
      </div>
      <div class="card">
        <div class="muted">Published Portfolios</div>
        <div style="font-size:1.8rem;font-weight:700;">${ov.publishedCount}</div>
      </div>
      <div class="card">
        <div class="muted">Caffeine Cache (${esc(ov.cache?.name || 'githubSnapshots')})</div>
        <div style="font-size:1.1rem;font-weight:600;margin:4px 0;">
          Size: ${ov.cache?.estimatedSize ?? 0} · Hits: ${ov.cache?.hitCount ?? 0} · Misses: ${ov.cache?.missCount ?? 0}
        </div>
        <button class="btn btn-danger btn-sm" id="btn-evict-cache">Evict Cache</button>
      </div>
    </div>

    <div class="card" style="margin-bottom:20px;">
      <h2 class="h2">All Portfolios</h2>
      <table>
        <thead><tr><th>Slug</th><th>GitHub User</th><th>Template</th><th>Status</th><th>Edited Fields</th><th>Actions</th></tr></thead>
        <tbody>
          ${ov.portfolios.map(p => `
            <tr>
              <td class="mono">/u/${esc(p.slug)}</td>
              <td>@${esc(p.user.githubUsername)}</td>
              <td>${esc(p.template.name)}</td>
              <td><span class="pill ${p.published ? 'pill-published' : 'pill-draft'}">${p.published ? 'Published' : 'Draft'}</span></td>
              <td class="mono">${esc((p.editedFields || []).join(', ') || 'none')}</td>
              <td>
                <a class="btn btn-sm" href="/u/${encodeURIComponent(p.slug)}/resume.pdf?preview=true" target="_blank">PDF</a>
              </td>
            </tr>
          `).join('')}
        </tbody>
      </table>
    </div>

    <div class="card">
      <h2 class="h2">Recent GitHub Snapshots</h2>
      <table>
        <thead><tr><th>ID</th><th>Username</th><th>Repos</th><th>Total Stars</th><th>Source</th><th>Fetched At</th></tr></thead>
        <tbody>
          ${ov.snapshots.map(s => `
            <tr>
              <td class="mono">#${s.id}</td>
              <td>@${esc(s.username)}</td>
              <td>${s.repoCount}</td>
              <td>${s.totalStars}</td>
              <td class="mono">${esc(s.source)}</td>
              <td class="mono">${esc(s.fetchedAt)}</td>
            </tr>
          `).join('')}
        </tbody>
      </table>
    </div>
  `;
}

function render() {
  const root = document.getElementById('app');
  if (state.route === 'public') {
    root.innerHTML = `
      <div class="topbar">
        <div class="brand">
          <span class="brand-badge">PORTFOLIO</span>
          <span>/u/${esc(state.publicSlug)}</span>
        </div>
        <a class="btn btn-sm" href="/">Open Creator Studio</a>
      </div>
      <div class="container">
        ${state.publicPortfolio
          ? renderPortfolioPreview(state.publicPortfolio, true)
          : `<div class="card"><h2>Portfolio Unavailable</h2><p class="muted">${esc(state.publicError || 'Not found or not published yet.')}</p></div>`}
      </div>
    `;
    return;
  }

  root.innerHTML = `
    <div class="topbar">
      <div class="brand">
        <span class="brand-badge">PS01</span>
        <span>GitHub Portfolio Generator</span>
      </div>
      <div class="nav-tabs">
        <button class="tab-btn ${state.tab === 'creator' ? 'active' : ''}" id="tab-creator">Creator Studio</button>
        <button class="tab-btn ${state.tab === 'admin' ? 'active' : ''}" id="tab-admin">Admin & Cache</button>
      </div>
    </div>
    <div class="container">
      ${state.tab === 'creator' ? renderCreatorStudio() : renderAdminConsole()}
    </div>
    ${state.toast ? `<div class="toast">${esc(state.toast)}</div>` : ''}
  `;

  bindEvents();
}

function bindEvents() {
  document.getElementById('tab-creator')?.addEventListener('click', () => { state.tab = 'creator'; render(); });
  document.getElementById('tab-admin')?.addEventListener('click', () => { state.tab = 'admin'; loadAdminData(); });

  document.getElementById('btn-generate')?.addEventListener('click', () => {
    const val = document.getElementById('gh-username')?.value;
    startGeneration(val, false);
  });
  document.getElementById('btn-demo')?.addEventListener('click', () => {
    const input = document.getElementById('gh-username');
    if (input) input.value = 'demo';
    startGeneration('demo', false);
  });

  document.querySelectorAll('[data-select-tpl]').forEach(btn => {
    btn.addEventListener('click', () => {
      state.selectedTemplateId = btn.getAttribute('data-select-tpl');
      render();
    });
  });

  document.getElementById('portfolio-switcher')?.addEventListener('change', (e) => {
    const id = Number(e.target.value);
    state.activePortfolio = state.portfolios.find(p => p.id === id) || null;
    render();
  });

  document.getElementById('btn-resync-cached')?.addEventListener('click', () => {
    if (state.activePortfolio) startGeneration(state.activePortfolio.user.githubUsername, false);
  });
  document.getElementById('btn-resync-fresh')?.addEventListener('click', () => {
    if (state.activePortfolio) startGeneration(state.activePortfolio.user.githubUsername, true);
  });

  document.getElementById('btn-save-slug')?.addEventListener('click', () => {
    const slug = document.getElementById('ed-slug')?.value;
    savePortfolioPatch({ slug });
  });
  document.getElementById('ed-template')?.addEventListener('change', (e) => {
    savePortfolioPatch({ templateId: e.target.value });
  });
  document.getElementById('btn-toggle-publish')?.addEventListener('click', () => {
    savePortfolioPatch({ published: !state.activePortfolio.published });
  });
  document.getElementById('btn-save-copy')?.addEventListener('click', () => {
    savePortfolioPatch({
      headline: document.getElementById('ed-headline')?.value,
      summary: document.getElementById('ed-summary')?.value
    });
  });

  document.getElementById('btn-toggle-custom')?.addEventListener('click', () => {
    state.showCustomForm = !state.showCustomForm;
    render();
  });
  document.getElementById('btn-cancel-custom')?.addEventListener('click', () => {
    state.showCustomForm = false;
    render();
  });
  document.getElementById('btn-add-custom')?.addEventListener('click', () => {
    addCustomProject({
      title: document.getElementById('cp-title')?.value,
      description: document.getElementById('cp-desc')?.value,
      aiHighlights: document.getElementById('cp-desc')?.value,
      primaryLanguage: document.getElementById('cp-lang')?.value,
      repoUrl: document.getElementById('cp-url')?.value
    });
  });

  document.querySelectorAll('[data-move-up]').forEach(btn => {
    btn.addEventListener('click', () => moveProject(Number(btn.getAttribute('data-move-up')), -1));
  });
  document.querySelectorAll('[data-move-down]').forEach(btn => {
    btn.addEventListener('click', () => moveProject(Number(btn.getAttribute('data-move-down')), 1));
  });
  document.querySelectorAll('[data-toggle-hide]').forEach(btn => {
    btn.addEventListener('click', () => {
      const id = Number(btn.getAttribute('data-toggle-hide'));
      const currentlyHidden = btn.getAttribute('data-hidden') === 'true';
      saveProjectPatch(id, { hidden: !currentlyHidden });
    });
  });
  document.querySelectorAll('[data-save-proj]').forEach(btn => {
    btn.addEventListener('click', () => {
      const id = Number(btn.getAttribute('data-save-proj'));
      const title = document.querySelector(`[data-proj-title="${id}"]`)?.value;
      const aiHighlights = document.querySelector(`[data-proj-highlights="${id}"]`)?.value;
      saveProjectPatch(id, { title, aiHighlights });
    });
  });
  document.querySelectorAll('[data-del-custom]').forEach(btn => {
    btn.addEventListener('click', () => deleteCustomProject(Number(btn.getAttribute('data-del-custom'))));
  });

  document.getElementById('btn-evict-cache')?.addEventListener('click', async () => {
    await api('/api/admin/cache/evict', { method: 'POST' });
    showToast('Caffeine cache evicted');
    loadAdminData();
  });
}

bootstrap();
