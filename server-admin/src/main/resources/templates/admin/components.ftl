<#import "_layout.ftl" as layout>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Components<@layout.uid "admin:components.header"/></h1>
  <p class="muted">Design reusable components visually or with AI, then drop them onto any screen from the editor.</p>
  <#if error?has_content><p class="error" role="alert">${error}</p></#if>
  <div class="card">
    <table>
      <thead><tr><#if phone><th><span class="visually-hidden">Preview</span></th></#if><th>Id</th><th>Title</th><th>Status</th><th>Version</th><th>Last published</th><th></th></tr></thead>
      <tbody>
      <#list components as c>
        <tr>
          <#if phone><td class="thumb thumb-wide"><a href="/admin/components/${c.id?url}<#if c.designed>/design</#if>" tabindex="-1" aria-hidden="true"><img data-theme-thumb="true" src="/admin/components/${c.id?url}/thumb.png" width="180" loading="lazy" alt=""></a></td></#if>
          <td><a href="/admin/components/${c.id?url}<#if c.designed>/design</#if>"><code>${c.id}</code></a></td>
          <td>${c.title}<#if c.description?has_content><br><span class="muted">${c.description}</span></#if></td>
          <td><span class="status status-${c.status}">${c.status}</span></td>
          <td class="muted">v${c.version?c}<#if c.rcVersion?has_content> · RC ${c.rcVersion}</#if></td>
          <td class="muted"><#if c.publishedAt?has_content><time datetime="${c.publishedAtIso}" title="${c.publishedAtExact}">${c.publishedAt}</time> · ${c.publishedBy}<#else>never</#if></td>
          <td style="text-align: right">
            <#if canEdit>
              <details class="menu">
                <summary aria-label="Actions for ${c.id}">⋯</summary>
                <div class="menu-list">
                  <form method="post" action="/admin/components/${c.id?url}/delete" style="margin:0"><button type="submit" class="danger">Remove</button></form>
                </div>
              </details>
            </#if>
          </td>
        </tr>
      <#else>
        <tr><td colspan="<#if phone>7<#else>6</#if>" class="muted">No components yet.</td></tr>
      </#list>
      </tbody>
    </table>
  </div>
  <#if canEdit>
  <h2>New component<@layout.uid "admin:components.new"/></h2>
  <style>
    .size-pick { border: 0; margin: 12px 0; padding: 0; }
    .size-pick legend { font-weight: 600; padding: 0; }
    .size-pick .help { margin: 2px 0 8px; font-size: 13px; }
    .size-options { display: flex; flex-wrap: wrap; gap: 8px; }
    .size-option { display: grid; grid-template-columns: auto 1fr; grid-template-rows: auto auto; column-gap: 8px; align-items: center;
                   margin: 0; padding: 8px 10px; border: 1px solid var(--line); border-radius: 8px; cursor: pointer; font-weight: 400; min-width: 150px; }
    .size-option:has(input:checked) { border-color: var(--accent); box-shadow: inset 0 0 0 1px var(--accent); }
    .size-option input { position: absolute; opacity: 0; pointer-events: none; }
    .size-option:has(input:focus-visible) { outline: 2px solid var(--accent); outline-offset: 2px; }
    .size-shape { grid-row: 1 / 3; width: 60px; height: 44px; display: flex; align-items: center; justify-content: center; }
    .size-shape span { display: block; border: 2px solid var(--accent); border-radius: 4px; box-sizing: border-box; }
    .size-option .muted { font-size: 12px; }
    .size-custom { margin-top: 8px; }
    .size-custom[hidden] { display: none; } /* .row sets display: flex */
  </style>
  <form class="card" method="post" action="/admin/components">
    <div class="row">
      <div><label for="id">Id</label><input id="id" name="id" required pattern="[a-z0-9][a-z0-9_\-]{0,63}" value="${newId}" placeholder="e.g. promo-tile"></div>
    </div>
    <fieldset class="size-pick">
      <legend>How much space does it need?<@layout.uid "admin:components.new.size"/></legend>
      <p class="muted help">The canvas you draw on. Its height is the height on the phone; the width follows the phone, so you can change all of it later in the designer.</p>
      <div class="size-options">
        <#list sizePresets as p>
        <label class="size-option">
          <input type="radio" name="size" value="${p.key}"<#if newSize == p.key> checked</#if>>
          <span class="size-shape" aria-hidden="true"><span style="width: ${(p.fill?number * 56)?round?c}px; height: ${(p.height / 360 * 56)?round?c}px"></span></span>
          <strong>${p.label}</strong>
          <span class="muted">${p.hint}</span>
        </label>
        </#list>
        <label class="size-option">
          <input type="radio" name="size" value="custom"<#if newSize == "custom"> checked</#if>>
          <span class="size-shape" aria-hidden="true"><span style="width: 40px; height: 24px; border-style: dashed"></span></span>
          <strong>Custom</strong>
          <span class="muted">your own numbers</span>
        </label>
      </div>
      <div class="row size-custom" id="size-custom"<#if newSize != "custom"> hidden</#if>>
        <div><label for="size-width">Canvas width (dp)</label><input id="size-width" name="width" type="number" min="40" max="2000" value="${newWidth}"></div>
        <div><label for="size-height">Canvas height (dp)</label><input id="size-height" name="height" type="number" min="8" max="2000" value="${newHeight}"></div>
        <div><label for="size-fill">Width on screen</label>
          <select id="size-fill" name="fill">
            <option value="1"<#if newFill == "1"> selected</#if>>Full width (100%)</option>
            <option value="0.5"<#if newFill == "0.5"> selected</#if>>Half width (50%)</option>
          </select>
        </div>
      </div>
    </fieldset>
    <button type="submit">Create and start drawing</button>
  </form>
  <script>
    // Custom shows its numbers; a preset hides them (the server ignores them then).
    document.querySelectorAll('input[name=size]').forEach(function (radio) {
      radio.addEventListener('change', function () {
        document.getElementById('size-custom').hidden = document.querySelector('input[name=size]:checked').value !== 'custom';
      });
    });
  </script>
  </#if>
</main>
</@layout.page>
