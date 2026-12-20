<#import "_layout.ftl" as layout>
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
              <div style="margin-top:8px;padding:8px;background:#fff;border-radius:6px;display:inline-block;width:136px">${a.qrSvg?no_esc}</div>
              <div class="muted" style="font:11px var(--mono);margin-top:4px;word-break:break-all"><a href="${a.connectUrl}">${a.connectUrl}</a></div>
            </details>
            <#if isAdmin!false>
              <div style="position:relative;z-index:2;display:flex;gap:8px;flex-wrap:wrap;margin-top:auto;padding-top:8px">
                <#if !a.isDefault>
                  <form method="post" action="/admin/apps/${a.slug}/default" style="margin:0">
                    <button type="submit" class="chip" style="margin:0" title="Apps installed with the server root URL will show ${a.name} instead">Make default</button>
                  </form>
                </#if>
                <#if a.canDelete>
                  <details style="margin:0">
                    <summary class="chip" style="cursor:pointer;list-style:none;color:var(--error)">Delete</summary>
                    <form method="post" action="/admin/apps/${a.slug}/delete" style="margin-top:8px;display:flex;gap:6px;align-items:center">
                      <input name="confirm" placeholder="Type ${a.slug}" required style="width:140px;padding:4px 8px;font-size:12px">
                      <button type="submit" style="margin:0;padding:5px 10px;background:var(--error)">Confirm</button>
                    </form>
                  </details>
                </#if>
              </div>
            </#if>
          </div>
        </article>
      </#list>
    </div>
  </#if>
</main>
<script>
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
