<#import "_layout.ftl" as layout>
<#macro linkForm alias app screen>
  <form method="post" action="/admin/live-links" class="row live-link-form" style="margin-top:8px">
    <#if alias?has_content><input type="hidden" name="alias" value="${alias}"><#else>
    <div><label>Link name (URL path)<input name="alias" placeholder="live" pattern="[a-z][a-z0-9-]{1,31}" maxlength="32" required></label></div></#if>
    <div><label>App
      <select name="app" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
        <#list apps as a><option value="${a.slug}"<#if a.slug == app> selected</#if>>${a.name} (${a.slug})</option></#list>
      </select></label></div>
    <div><label>First screen <span class="muted">(optional)</span><input name="screen" value="${screen}" placeholder="home screen"></label></div>
    <div style="flex:0 0 auto"><button type="submit"><#if alias?has_content>Switch<#else>Create link</#if></button></div>
  </form>
</#macro>
<@layout.page title="Apps" user=user role=role>
<main class="wide">
  <div class="editor-head">
    <h1>Apps <@layout.uid "admin:apps.header"/></h1>
    <#if notice?has_content><span class="ok header-notice">${notice}</span></#if>
  </div>
  <#if deleteError?has_content><p class="error">${deleteError}</p></#if>

  <#if isAdmin!false>
  <form class="card" id="new-app" method="post" action="/admin/apps" style="margin-bottom: 24px">
    <h2 style="margin-top: 0">Create app <@layout.uid "admin:apps.new"/></h2>
    <#if createError?has_content><p class="error">${createError}</p></#if>
    <div class="row">
      <div>
        <label for="app-slug">Slug (URL path, cannot be changed)</label>
        <input id="app-slug" name="slug" value="${newSlug}" placeholder="allegro" pattern="[a-z][a-z0-9-]{1,31}" maxlength="32" required>
      </div>
      <div>
        <label for="app-name">Display name</label>
        <input id="app-name" name="name" value="${newName}" placeholder="Allegro" maxlength="128" required>
      </div>
      <div>
        <label for="app-template">Start from</label>
        <select id="app-template" name="template" style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
          <option value=""<#if newTemplate == ""> selected</#if>>Empty app</option>
          <#list templates as t>
            <option value="${t.id}"<#if newTemplate == t.id> selected</#if>>${t.name}</option>
          </#list>
        </select>
      </div>
      <div style="flex: 0 0 auto">
        <button type="submit">Create app</button>
      </div>
    </div>
    <small id="slug-hint" class="muted" style="display:block;margin-top:6px">Slug: 2–32 chars: a–z, 0–9, -. Reserved: ${reservedSlugs}</small>
  </form>
  </#if>

  <#if apps?size == 0>
    <div class="card">
      <p class="muted" style="margin: 0">No apps yet.<#if isAdmin!false> Create one above to get started.</#if></p>
    </div>
  <#else>
    <#if isAdmin!false && apps?size gt 1>
      <p class="muted" id="default-app-note" style="margin: 0 0 12px">The default app is also served at the server root (without <code>/slug</code>): apps installed with the root URL switch to whichever app you make default.</p>
    </#if>
    <div class="screen-grid">
      <#list apps as a>
        <article class="screen-card<#if !a.hasThumb> no-thumb</#if>" style="cursor: default">
          <#if a.hasThumb>
            <a class="screen-thumb" href="/admin/apps/${a.slug}/screens" tabindex="-1" aria-hidden="true">
              <div class="thumb-phone">
                <#if a.thumbChrome?is_hash && a.thumbChrome.toolbar>
                  <div class="thumb-bar">
                    <#if a.thumbChrome.navigation?has_content><svg viewBox="0 0 24 24"><path d="${a.thumbChrome.navigation}"/></svg></#if>
                    <span class="thumb-bar-title"></span>
                    <#list a.thumbChrome.actions as p><#if p?has_content><svg viewBox="0 0 24 24"><path d="${p}"/></svg></#if></#list>
                  </div>
                </#if>
                <img data-theme-thumb="true" data-base-src="${a.thumbUrl}" width="90" height="200" loading="lazy" alt="">
                <#if a.thumbChrome?is_hash && (a.thumbChrome.tabs?size > 0)>
                  <div class="thumb-tabs">
                    <#list a.thumbChrome.tabs as tab>
                      <span class="thumb-tab<#if tab.selected> selected</#if>"><#if tab.icon?has_content><svg viewBox="0 0 24 24"><path d="${tab.icon}"/></svg></#if></span>
                    </#list>
                  </div>
                </#if>
              </div>
            </a>
          </#if>
          <div class="screen-body" style="display:flex;flex-direction:column;gap:8px;flex:1;min-width:0">
            <div style="display:flex;align-items:baseline;gap:8px;flex-wrap:wrap">
              <a class="screen-title" href="/admin/apps/${a.slug}/screens" style="font-weight:700;font-size:16px">${a.name}</a>
              <#if a.isDefault><span class="status status-live">default</span></#if>
              <span class="status status-unpublished">${a.role}</span>
            </div>
            <div class="muted" style="font:12px var(--mono);word-break:break-all">${a.publicUrl}</div>
            <div class="muted" style="font-size:13px">${a.screenCount} <#if a.screenCount == 1>screen<#else>screens</#if></div>
            <details style="position:relative;z-index:2;margin-top:4px">
              <summary class="muted" style="cursor:pointer;font:12px var(--mono)">Preview QR</summary>
              <div class="app-qr">${a.qrSvg?no_esc}</div>
              <div class="muted" style="font:11px var(--mono);margin-top:4px;word-break:break-all"><a href="${a.connectUrl}">${a.connectUrl}</a></div>
              <div class="muted" style="font:11px var(--mono);margin-top:4px"><a href="${a.playUrl}">Open in the browser</a></div>
            </details>
            <#if isAdmin!false>
              <div style="position:relative;z-index:2;display:flex;gap:8px;flex-wrap:wrap;margin-top:auto;padding-top:8px">
                <#if !a.isDefault>
                  <form method="post" action="/admin/apps/${a.slug}/default" style="margin:0">
                    <button type="submit" class="chip" style="margin:0" title="Apps installed with the server root URL will show ${a.name} instead">Make default</button>
                  </form>
                </#if>
                <#if a.canDelete>
                  <button type="button" class="chip app-delete" style="margin:0 0 0 auto" data-dialog="delete-${a.slug}"
                          aria-label="Delete ${a.name}" title="Delete ${a.name}">
                    <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M10 11v6M14 11v6M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12M9 7V4h6v3"/></svg>
                  </button>
                  <dialog id="delete-${a.slug}" class="app-dialog">
                    <form method="post" action="/admin/apps/${a.slug}/delete" style="margin:0">
                      <h3>Delete ${a.name}?</h3>
                      <p class="muted">Its screens, drafts, history, settings and media are removed for good. Phones using
                        <code>/${a.slug}</code> stop working. Type <strong>${a.slug}</strong> to confirm.</p>
                      <input name="confirm" placeholder="${a.slug}" required autocomplete="off" pattern="${a.slug}" style="width:100%">
                      <div class="app-dialog-actions">
                        <button type="button" class="chip" data-close>Cancel</button>
                        <button type="submit" class="danger-solid">Delete app</button>
                      </div>
                    </form>
                  </dialog>
                </#if>
              </div>
            </#if>
          </div>
        </article>
      </#list>
    </div>
  </#if>

  <#if apps?size != 0 && ((isAdmin!false) || liveLinks?size != 0)>
  <section class="card" id="live-links" style="margin-top: 24px">
    <h2 style="margin-top: 0">Live links <@layout.uid "admin:apps.liveLinks"/></h2>
    <p class="muted" style="margin-top: 0">An address whose app you can change at any time: phones and browsers connected to it switch at once.</p>
    <#if linkError?has_content><p class="error" role="alert">${linkError}</p></#if>
    <#list liveLinks as l>
      <div class="live-link" style="display:flex;gap:16px;align-items:flex-start;flex-wrap:wrap;padding:12px 0;border-top:1px solid var(--line)">
        <div class="app-qr" style="margin:0">${l.qrSvg?no_esc}</div>
        <div style="flex:1;min-width:240px">
          <div style="font:13px var(--mono);word-break:break-all"><a href="${l.connectUrl}">${l.publicUrl}</a> · <a href="${l.playUrl}">in the browser</a></div>
          <#if isAdmin!false>
            <@linkForm l.alias l.app l.screen/>
            <form method="post" action="/admin/live-links/${l.alias}/delete" style="margin:8px 0 0">
              <button type="submit" class="chip" style="margin:0">Remove link</button>
            </form>
          <#else>
            <p class="muted">Shows ${l.app}<#if l.screen?has_content> / ${l.screen}</#if></p>
          </#if>
        </div>
      </div>
    </#list>
    <#if isAdmin!false>
      <h3>New live link</h3><@linkForm "" "" ""/>
      <h3>Server password</h3>
      <p class="muted" style="margin-top: 0"><#if playLocked>Set: phones and <code>/play</code> pages need it for every app on this server.<#else>Not set: anyone with the address can open every app on this server.</#if>
        Phones ask for it when they connect. Apps built before this feature, or without the password, cannot connect to a locked server.</p>
      <div style="display:flex;gap:8px;align-items:flex-end;flex-wrap:wrap">
        <form method="post" action="/admin/live-links/password" id="play-password-form" style="display:flex;gap:8px;align-items:flex-end;margin:0">
          <label>New password<input type="password" name="password" minlength="8" maxlength="71" autocomplete="new-password" required></label>
          <button type="submit"><#if playLocked>Change<#else>Set password</#if></button>
        </form>
        <#if playLocked>
          <form method="post" action="/admin/live-links/password" id="play-password-remove" style="margin:0">
            <button type="submit" class="chip" style="margin:0">Remove password</button>
          </form>
        </#if>
      </div>
    </#if>
  </section>
  </#if>
</main>
<style>
  .app-qr { margin-top: 8px; padding: 8px; background: #fff; border-radius: 6px; width: 136px; box-sizing: border-box; }
  .app-qr svg { display: block; width: 100%; height: auto; }
  button.app-delete { display: inline-flex; align-items: center; padding: 4px 6px; color: var(--error); }
  button.app-delete svg { width: 16px; height: 16px; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; stroke-linejoin: round; }
  dialog.app-dialog { padding: 20px; border: 1px solid var(--line); border-radius: 10px; background: var(--card); color: var(--fg);
    max-width: 400px; width: calc(100vw - 32px); box-shadow: 0 16px 48px rgba(0,0,0,.4); }
  dialog.app-dialog::backdrop { background: rgba(0,0,0,.55); }
  dialog.app-dialog h3 { margin: 0 0 8px; font-size: 16px; }
  .app-dialog-actions { display: flex; justify-content: flex-end; gap: 8px; margin-top: 14px; }
  .app-dialog-actions button { margin: 0; }
  button.danger-solid { background: var(--error); }
</style>
<script>
  document.querySelectorAll("[data-dialog]").forEach(function (b) {
    const dialog = document.getElementById(b.dataset.dialog);
    b.addEventListener("click", function () { dialog.showModal(); dialog.querySelector("input").focus(); });
    dialog.querySelector("[data-close]").addEventListener("click", function () { dialog.close(); });
  });
  (function () {
    const input = document.getElementById("app-slug");
    const hint = document.getElementById("slug-hint");
    if (!input || !hint) return;
    const reserved = new Set("${reservedSlugs}".split(", "));
    const pattern = /^[a-z][a-z0-9-]{1,31}$/;
    input.addEventListener("input", function () {
      const v = input.value.trim().toLowerCase();
      if (!v) { input.setCustomValidity(""); return; }
      if (!pattern.test(v)) input.setCustomValidity("Use 2-32 lowercase letters, digits, or '-' starting with a letter.");
      else if (reserved.has(v)) input.setCustomValidity("'" + v + "' is reserved by the server.");
      else input.setCustomValidity("");
    });
  })();
</script>
</@layout.page>
