<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Screens<@layout.uid "admin:screens.header"/></h1>
  <#if canEdit>
  <#-- Compact create bar (owner 2026-12-08, ADR 0044): the rail already lists Templates/Components, so
       the two big action-cards were redundant landing-page energy; a slim toolbar keeps creating
       first without pushing the list below the fold. -->
  <div class="create-bar">
    <a class="bar-link" href="${appBase}/templates" title="A whole app (news, shop, events, weather) in one click.">Start from a template <span aria-hidden="true">→</span></a>
    <#if hasComponents!false>
    <a class="bar-link" href="${appBase}/components" title="Design reusable cards, tiles and widgets visually or with AI.">Custom components <span aria-hidden="true">→</span></a>
    </#if>
  </div>
  </#if>
  <#-- Creating comes first, above the list (owner 2026-12-06). -->
  <#if canEdit>
  <h2>New screen<@layout.uid "admin:screens.new"/></h2>
  <form class="card" method="post" action="${appBase}/screens">
    <#if error??><p class="error" role="alert">${error}</p></#if>
    <div class="row">
      <div><label for="id">Id</label><input id="id" name="id" required pattern="[a-z0-9][a-z0-9_\-]{0,63}" value="${newId!""}" placeholder="e.g. settings"></div>
      <div><label for="title">Title</label><input id="title" name="title" value="${newTitle!""}" placeholder="shown in the app bar"></div>
      <div style="flex: 0 0 auto"><button type="submit">Create draft</button></div>
    </div>
  </form>
  </#if>
  <#if homeError??><p class="error" role="alert">${homeError}</p></#if>
  <#if canEdit && (screens?size gt 1)><p class="muted help" id="screen-order-hint">Drag a screen to change the order of this list (the apps are not affected). <span id="screen-order-status" role="status"></span></p></#if>
  <div class="screen-grid"<#if canEdit> data-sortable="true"</#if>>
    <#list screens as s>
    <article class="screen-card<#if !phone> no-thumb</#if>" data-screen-id="${s.id}"<#if canEdit> draggable="true"</#if>>
      <#if phone>
      <a class="screen-thumb" href="${appBase}/screens/${s.id?url}" tabindex="-1" aria-hidden="true" draggable="false">
        <span class="thumb-phone">
          <#-- T-088: the app's toolbar and tabs (not in the rendered document), as on the phone. -->
          <#if (s.chrome.toolbar)!false>
          <span class="thumb-bar">
            <#if s.chrome.navigation?has_content><svg viewBox="0 0 24 24"><path d="${s.chrome.navigation}"/></svg></#if>
            <span class="thumb-bar-title"></span>
            <#list s.chrome.actions as a><#if a?has_content><svg viewBox="0 0 24 24"><path d="${a}"/></svg></#if></#list>
          </span>
          </#if>
          <img data-theme-thumb="true" data-base-src="${appBase}/screens/${s.id?url}/thumb.png" width="90" height="200" loading="lazy" alt="" draggable="false">
          <#if (s.chrome.tabs)?? && s.chrome.tabs?has_content>
          <span class="thumb-tabs">
            <#list s.chrome.tabs as t><span class="thumb-tab<#if t.selected> selected</#if>"><#if t.icon?has_content><svg viewBox="0 0 24 24"><path d="${t.icon}"/></svg></#if></span></#list>
          </span>
          </#if>
        </span>
      </a>
      </#if>
      <div class="screen-info">
        <a class="screen-title" href="${appBase}/screens/${s.id?url}" draggable="false">${s.title}</a>
        <code class="screen-id">${s.id}</code>
        <div class="screen-badges">
          <span class="status status-${s.status}">${s.status}</span>
          <#if s.isHome><span class="status status-live">home</span></#if>
          <#if s.liveEveryMs gt 0><span class="live-badge" title="Live updates every ${s.liveEveryMs?c} ms"><span class="live-dot" style="animation-duration: ${s.liveEveryMs?c}ms"></span>${s.liveEveryMs?c} ms</span></#if>
        </div>
        <p class="screen-meta"><#if s.publishedAt?has_content><#if s.status == "draft">Draft pending · live published <#else>Published </#if><time datetime="${s.publishedAtIso}" title="${s.publishedAtExact}">${s.publishedAt}</time><br>by ${s.publishedBy}<#else>Never published</#if></p>
      </div>
      <#if canEdit && !s.isHome>
        <details class="menu screen-menu">
          <summary aria-label="Actions for ${s.id}">⋯</summary>
          <div class="menu-list">
            <#if s.isLive>
              <form method="post" action="${appBase}/screens/${s.id?url}/home" style="margin:0"><button type="submit">Set as home</button></form>
            </#if>
            <form method="post" action="${appBase}/screens/${s.id?url}/delete" style="margin:0"><button type="submit" class="danger">Remove</button></form>
          </div>
        </details>
      </#if>
    </article>
    <#else>
    <p class="muted">No screens yet.</p>
    </#list>
  </div>
</main>
<#if canEdit>
<script><#noparse>
  // Drag and drop to reorder the screen cards (admin list only); the order is saved on drop.
  (function () {
    const grid = document.querySelector('.screen-grid[data-sortable]');
    if (!grid) return;
    const status = document.getElementById("screen-order-status");
    let dragged = null;
    let before = null;
    function ids() { return Array.from(grid.querySelectorAll(".screen-card")).map(function (c) { return c.dataset.screenId; }); }
    grid.addEventListener("dragstart", function (e) {
      const card = e.target.closest(".screen-card");
      if (!card) return;
      dragged = card;
      before = ids().join(",");
      card.classList.add("dragging");
      e.dataTransfer.effectAllowed = "move";
      e.dataTransfer.setData("text/plain", card.dataset.screenId);
    });
    grid.addEventListener("dragover", function (e) {
      if (!dragged) return;
      e.preventDefault();
      const over = e.target.closest(".screen-card");
      if (!over || over === dragged) return;
      const r = over.getBoundingClientRect();
      // Grid flows left to right, then down: compare along the row when on the same line.
      const after = Math.abs(e.clientY - (r.top + r.height / 2)) < r.height / 2
        ? e.clientX > r.left + r.width / 2
        : e.clientY > r.top + r.height / 2;
      grid.insertBefore(dragged, after ? over.nextSibling : over);
    });
    grid.addEventListener("drop", function (e) { if (dragged) e.preventDefault(); });
    grid.addEventListener("dragend", async function () {
      if (!dragged) return;
      dragged.classList.remove("dragging");
      dragged = null;
      const order = ids();
      if (order.join(",") === before) return;
      const body = new URLSearchParams();
      order.forEach(function (id) { body.append("id", id); });
      status.textContent = "Saving…";
      try {
        const base = location.pathname.replace(/\/screens.*$/, "") || "/admin";
        const res = await fetch(base + "/screen-order", { method: "POST", body: body });
        status.textContent = res.ok ? "Order saved" : "Could not save the order";
      } catch (err) {
        status.textContent = "Could not save the order";
      }
    });
  })();
</#noparse></script>
</#if>
</@layout.page>
