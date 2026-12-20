<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Components<@layout.uid "admin:components.header"/></h1>
  <p class="muted">Design reusable components visually or with AI, then drop them onto any screen from the editor.</p>
  <#if error?has_content><p class="error" role="alert">${error}</p></#if>
  <#-- Creating comes first, above the list (owner 2026-12-06). -->
  <#if canEdit>
  <h2>New component<@layout.uid "admin:components.new"/></h2>
  <form class="card" method="post" action="${appBase}/components">
    <div class="row">
      <div><label for="id">Id</label><input id="id" name="id" required pattern="[a-z0-9][a-z0-9_\-]{0,63}" value="${newId}" placeholder="e.g. promo-tile"></div>
      <div style="flex: 0 0 auto"><button type="submit">Create draft</button></div>
    </div>
  </form>
  </#if>
  <#if components?has_content>
  <#-- Two sections (owner 2026-12-06): components a screen uses (draft or live JSON) and the ones none uses. -->
  <section id="components-used" class="components-section">
    <h2>Used on screens <span class="muted count">${used?size}</span><@layout.uid "admin:components.used"/></h2>
    <#if used?has_content><@componentTable used true/><#else><p class="muted">No screen uses a component yet: add one from a screen's visual editor.</p></#if>
  </section>
  <section id="components-unused" class="components-section">
    <h2>Not used <span class="muted count">${unused?size}</span><@layout.uid "admin:components.unused"/></h2>
    <#if unused?has_content><@componentTable unused false/><#else><p class="muted">Every component is used on a screen.</p></#if>
  </section>
  <#else>
  <div class="card"><p class="muted">No components yet.</p></div>
  </#if>
</main>
</@layout.page>

<#macro componentTable rows usedSection>
  <div class="card">
    <table class="components-table">
      <thead><tr><th class="thumb-head">Component</th><th>Id</th><#if usedSection><th>Screens</th></#if><th>Status</th><th>Version</th><th>Last published</th><th></th></tr></thead>
      <tbody>
      <#list rows as c>
        <tr data-component="${c.id}">
          <td class="thumb thumb-wide col-title">
            <div class="comp-meta">
              <a href="${appBase}/components/${c.id?url}<#if c.designed>/design</#if>"><strong>${c.title}</strong></a>
              <#if c.description?has_content><div class="muted desc">${c.description}</div></#if>
            </div>
            <#if phone><a class="comp-preview" href="${appBase}/components/${c.id?url}<#if c.designed>/design</#if>" tabindex="-1" aria-hidden="true"><img data-theme-thumb="true" data-base-src="${appBase}/components/${c.id?url}/thumb.png" width="180" loading="lazy" alt=""></a></#if>
          </td>
          <td class="col-id"><a href="${appBase}/components/${c.id?url}<#if c.designed>/design</#if>"><code>${c.id}</code></a></td>
          <#if usedSection><td class="used-on"><div class="screen-pills"><#list c.usedOn as screen><a class="screen-pill" href="${appBase}/screens/${screen?url}"><code>${screen}</code></a></#list></div></td></#if>
          <td><span class="status status-${c.status}">${c.status}</span></td>
          <td class="muted col-version" title="v${c.version?c}<#if c.rcVersion?has_content> · RC ${c.rcVersion}</#if>">v${c.version?c}<#if c.rcVersion?has_content> · RC ${c.rcVersion}</#if></td>
          <td class="muted col-published">
            <#if c.publishedAt?has_content>
              <time datetime="${c.publishedAtIso}" title="${c.publishedAtExact}">${c.publishedAt}</time>
              <#if c.publishedBy?has_content>
                <span class="author-chip" title="${c.publishedBy}"><#if c.publishedByInitial?has_content><span class="author-avatar" aria-hidden="true">${c.publishedByInitial}</span></#if><span class="author-name">${c.publishedByShort}</span></span>
              </#if>
            <#else>never</#if>
          </td>
          <td class="col-actions">
            <#if canEdit>
              <details class="menu">
                <summary aria-label="Actions for ${c.id}">⋯</summary>
                <div class="menu-list">
                  <form method="post" action="${appBase}/components/${c.id?url}/delete" style="margin:0"><button type="submit" class="danger">Remove</button></form>
                </div>
              </details>
            </#if>
          </td>
        </tr>
      </#list>
      </tbody>
    </table>
  </div>
</#macro>
