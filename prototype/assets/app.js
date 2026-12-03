/* ============================================================
   短链服务 · 原型共享脚本
   仅做交互演示：状态切换 / Toast / 复制 / 弹窗
   所有数据均为假数据，不发起任何真实请求
   ============================================================ */
(function () {
  'use strict';

  const params = new URLSearchParams(location.search);
  const state = params.get('state') || 'normal';

  const $ = (sel, root) => (root || document).querySelector(sel);
  const $$ = (sel, root) => Array.from((root || document).querySelectorAll(sel));

  /* ---------- Toast ---------- */
  function toast(message, type) {
    let host = $('#toasts');
    if (!host) {
      host = document.createElement('div');
      host.id = 'toasts';
      document.body.appendChild(host);
    }
    const el = document.createElement('div');
    el.className = 'toast' + (type ? ' ' + type : '');
    el.textContent = message;
    host.appendChild(el);
    setTimeout(() => {
      el.style.transition = 'opacity .2s, transform .2s';
      el.style.opacity = '0';
      el.style.transform = 'translateY(-6px)';
      setTimeout(() => el.remove(), 220);
    }, 2200);
  }

  /* ---------- 主题 ---------- */
  var THEME_KEY = 'sl-theme';
  var SUN = '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>';
  var MOON = '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>';

  function resolvedTheme() {
    var q = params.get('theme');
    if (q === 'dark' || q === 'light') return q;
    try {
      var saved = localStorage.getItem(THEME_KEY);
      if (saved === 'dark' || saved === 'light') return saved;
    } catch (e) { /* 隐私模式下忽略 */ }
    return window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }

  function paintTheme(theme) {
    document.documentElement.setAttribute('data-theme', theme);
    document.documentElement.style.colorScheme = theme;
    var btn = document.querySelector('.theme-toggle');
    if (btn) {
      btn.innerHTML = '<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" ' +
        'stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">' +
        (theme === 'dark' ? SUN : MOON) + '</svg>';
      btn.setAttribute('aria-label', theme === 'dark' ? '切换到浅色模式' : '切换到深色模式');
      btn.setAttribute('title', theme === 'dark' ? '切换到浅色模式' : '切换到深色模式');
    }
  }

  function initTheme() {
    var theme = resolvedTheme();
    paintTheme(theme);
    try { localStorage.setItem(THEME_KEY, theme); } catch (e) { /* ignore */ }

    var btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'theme-toggle';
    document.body.appendChild(btn);
    paintTheme(theme);

    btn.addEventListener('click', function () {
      var next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
      paintTheme(next);
      try { localStorage.setItem(THEME_KEY, next); } catch (e) { /* ignore */ }
      var u = new URL(location.href);
      u.searchParams.set('theme', next);
      history.replaceState(null, '', u.toString());
    });
  }

  /* ---------- 图标 ---------- */
  const ICONS = {
    logo: '<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>',
    link: '<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    trash: '<path d="M3 6h18M8 6V4h8v2M19 6l-1 14H6L5 6"/><path d="M10 11v5M14 11v5"/>',
    crown: '<path d="M3 7l4 4 5-7 5 7 4-4-2 12H5L3 7z"/>',
    receipt: '<path d="M6 3h12v18l-3-2-3 2-3-2-3 2V3z"/><path d="M9 8h6M9 12h6"/>',
    users: '<path d="M17 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/>',
    grid: '<rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/>',
    external: '<path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"/><path d="M15 3h6v6M10 14L21 3"/>',
    copy: '<rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>',
    search: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3"/>',
    clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    warn: '<path d="M12 9v4M12 17h.01"/><path d="M10.3 3.9L1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 16v-4M12 8h.01"/>',
    check: '<path d="M20 6L9 17l-5-5"/>',
    shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/>',
    logout: '<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="M16 17l5-5-5-5M21 12H9"/>',
    rotate: '<path d="M3 12a9 9 0 0 1 15-6.7L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-15 6.7L3 16"/><path d="M3 21v-5h5"/>'
  };
  function injectIcons(root) {
    $$('[data-icon]', root || document).forEach((el) => {
      const name = el.getAttribute('data-icon');
      if (!ICONS[name] || el.dataset.done) return;
      el.innerHTML = '<svg viewBox="0 0 24 24" width="100%" height="100%" fill="none" stroke="currentColor" ' +
        'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' + ICONS[name] + '</svg>';
      el.dataset.done = '1';
    });
  }

  /* ---------- 复制 ---------- */
  function copy(text, okMessage) {
    const done = () => toast(okMessage || '已复制到剪贴板', 'success');
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(done).catch(done);
    } else {
      const ta = document.createElement('textarea');
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      try { document.execCommand('copy'); } catch (e) { /* 原型环境忽略 */ }
      ta.remove();
      done();
    }
  }

  /* ---------- 弹窗 ---------- */
  function openModal(id) {
    const m = document.getElementById(id);
    if (!m) return;
    m.hidden = false;
    document.body.style.overflow = 'hidden';
    const focusable = m.querySelector('input, textarea, select, button');
    if (focusable) setTimeout(() => focusable.focus(), 30);
  }
  function closeModal(id) {
    const m = document.getElementById(id);
    if (!m) return;
    m.hidden = true;
    document.body.style.overflow = '';
  }

  /* ---------- 状态切换 ---------- */
  function applyState() {
    $$('[data-state]').forEach((el) => {
      el.hidden = el.getAttribute('data-state') !== state;
    });
    $$('[data-when]').forEach((el) => {
      const list = el.getAttribute('data-when').split(/\s+/);
      el.hidden = !list.includes(state);
    });
    document.body.setAttribute('data-current-state', state);
  }

  function buildStateBar() {
    const states = window.PAGE_STATES;
    if (!states || !states.length) return;
    const bar = document.createElement('div');
    bar.className = 'state-bar';
    const lbl = document.createElement('span');
    lbl.className = 'lbl';
    lbl.textContent = '原型状态';
    bar.appendChild(lbl);
    states.forEach((s) => {
      const b = document.createElement('button');
      b.type = 'button';
      b.textContent = s.label;
      if (s.key === state) b.className = 'on';
      b.addEventListener('click', () => {
        const u = new URL(location.href);
        u.searchParams.set('state', s.key);
        location.href = u.toString();
      });
      bar.appendChild(b);
    });
    document.body.appendChild(bar);
  }

  /* ---------- 侧边栏高亮 ---------- */
  function highlightNav() {
    const file = location.pathname.split('/').pop() || 'index.html';
    $$('.nav-item').forEach((a) => {
      const href = (a.getAttribute('href') || '').split('?')[0];
      a.classList.toggle('active', href === file);
    });
  }

  /* ---------- 表单小工具 ---------- */
  function fieldOf(input) {
    return input.closest('.field') || input.parentElement;
  }
  function setInvalid(input, message) {
    input.classList.add('invalid');
    const field = fieldOf(input);
    let err = field.querySelector('.err');
    if (!err) {
      err = document.createElement('div');
      err.className = 'err';
      field.appendChild(err);
    }
    err.textContent = message;
  }
  function clearInvalid(input) {
    input.classList.remove('invalid');
    const err = fieldOf(input).querySelector('.err');
    if (err) err.remove();
  }

  /* ---------- 通用：复制短链 ---------- */
  function bindCopyButtons() {
    $$('[data-copy]').forEach((btn) => {
      btn.addEventListener('click', () => copy(btn.getAttribute('data-copy')));
    });
  }

  document.addEventListener('DOMContentLoaded', function () {
    initTheme();
    applyState();
    buildStateBar();
    highlightNav();
    bindCopyButtons();
    injectIcons();

    document.addEventListener('click', (e) => {
      const closer = e.target.closest('[data-close-modal]');
      if (closer) closeModal(closer.getAttribute('data-close-modal'));
      const opener = e.target.closest('[data-open-modal]');
      if (opener) openModal(opener.getAttribute('data-open-modal'));
      if (e.target.classList && e.target.classList.contains('modal-mask')) {
        e.target.hidden = true;
        document.body.style.overflow = '';
      }
    });

    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') {
        $$('.modal-mask').forEach((m) => { m.hidden = true; });
        document.body.style.overflow = '';
      }
    });
  });

  window.App = {
    state, params, $, $$, toast, copy, openModal, closeModal, setInvalid, clearInvalid, injectIcons
  };
})();
