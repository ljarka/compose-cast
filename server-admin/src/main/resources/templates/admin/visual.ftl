<#import "_layout.ftl" as layout>
<#macro typeSelect name="type" only=[]>
  <select name="${name}" aria-label="Component type">
    <#list palette as g>
      <optgroup label="${g.name}">
        <#list g.types as t><#if only?size == 0 || only?seq_contains(t)><option value="${t}">${t}</option></#if></#list>
      </optgroup>
    </#list>
  </select>
</#macro>
<@layout.page title=title user=user role=role htmx=canEdit>
<#if brandJson?has_content><script type="application/json" id="brand-colors">${brandJson?no_esc}</script></#if>
<main class="wide editor<#if phone> with-phone</#if>">
  <p><a href="${appBase}/screens">← Screens</a> · <a href="#json-editor">JSON</a> · <a href="#history">History</a></p>
  <div class="editor-head">
    <h1><code>${id}</code> <span class="status status-${status}">${status}</span><#if liveEveryMs gt 0> <span class="live-badge" title="Live updates every ${liveEveryMs?c} ms"><span class="live-dot" style="animation-duration: ${liveEveryMs?c}ms"></span>live</span></#if><@layout.uid "admin:visual.header"/></h1>
    <#if notice?has_content><span class="ok header-notice" role="status">${notice}</span></#if>
  </div>
  <p class="muted">
    <#if publishedAt?has_content>Published <time datetime="${publishedAtIso}" title="${publishedAtExact}">${publishedAt}</time> by ${publishedBy}.<#else>Never published: apps do not see this screen.</#if>
    <#if status == "draft"> The editor shows the draft; apps still get the live version.</#if>
  </p>
  <#if canEdit>
  <div class="toolbar" style="margin-bottom: 16px">
    <button type="submit" form="screen-json-form" formaction="${appBase}/screens/${id?url}/publish">Publish</button>
    <button type="submit" form="screen-json-form" formaction="${appBase}/screens/${id?url}/preview">Preview on phone</button>
    <form class="undo-form" method="post" action="${appBase}/screens/${id?url}/visual/undo?node=${node?url}" style="display:inline;margin:0">
      <button type="submit" id="visual-undo" class="chip undo-btn" title="Undo (Ctrl+Z / Cmd+Z)" style="margin:0"<#if !(canUndo!false)> disabled</#if>><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5a5.5 5.5 0 0 1-5.5 5.5H11"/></svg>Undo</button>
    </form>
    <form class="undo-form" method="post" action="${appBase}/screens/${id?url}/visual/redo?node=${node?url}" style="display:inline;margin:0">
      <button type="submit" id="visual-redo" class="chip undo-btn" title="Redo (Ctrl+Shift+Z / Cmd+Shift+Z)" style="margin:0"<#if !(canRedo!false)> disabled</#if>><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 14 5-5-5-5"/><path d="M20 9H9.5A5.5 5.5 0 0 0 4 14.5A5.5 5.5 0 0 0 9.5 20H13"/></svg>Redo</button>
    </form>
    <span class="muted">Publish makes the current draft live for apps.</span>
  </div>
  </#if>
  <#if preview?has_content>
  <div class="card" id="preview" style="margin-bottom: 16px">
    <h2 style="margin-top: 0">Preview on your phone<@layout.uid "admin:visual.preview"/></h2>
    <div class="row" style="align-items: center">
      <div style="flex: 0 0 auto">${preview.qr?no_esc}</div>
      <div>
        <p>Scan with the phone's camera and tap <strong>Open in Compose Cast Preview</strong>. It shows
          the current JSON for 30 minutes; apps do not see it. Nothing was saved.</p>
        <p class="muted">On this phone: <a href="${preview.url}">open the preview</a>.
          No app yet? The page offers the download.</p>
      </div>
    </div>
  </div>
  </#if>
  <div class="split<#if phone> with-phone</#if>">
    <#-- The left column (one .tree for collapsing and drag and drop): the component tree, then a card with the
         custom components the screen uses and its error list (owner 2026-12-06). -->
    <nav class="tree tree-column" aria-label="Component tree" data-screen="${id}">
    <div class="card">
      <div class="tree-tools">
        <a href="${appBase}/screens/${id?url}/visual?node="<#if canEdit> data-path="" data-list="true"</#if><#if node == "" || mode == "source" || mode == "value" || mode == "new-source" || mode == "new-value" || mode == "sources" || mode == "values"> class="selected"</#if>>Screen</a>
        <button type="button" class="tree-all" data-collapse="true" title="Collapse every level">Collapse all</button>
        <button type="button" class="tree-all" data-collapse="false" title="Expand every level">Expand all</button><@layout.uid "admin:visual.tree"/>
      </div>
      <@treeRows tree/>
    </div>
    <section class="card screen-extras" aria-labelledby="custom-uses-title">
      <h2 id="custom-uses-title">Custom components<@layout.uid "admin:visual.customComponents"/></h2>
      <#if customUses?has_content>
        <ul class="custom-uses">
        <#list customUses as u>
          <li><a href="${appBase}/screens/${id?url}/visual?node=${u.firstPath?url}"<#if u.selected> class="selected"</#if> title="Select its first use in the tree"><code>${u.id}</code><#if u.count gt 1> <span class="muted">×${u.count}</span></#if></a><a class="edit-component" href="${u.link}" title="Edit component ${u.id}">Edit</a></li>
        </#list>
        </ul>
      <#else>
        <p class="muted">None: add one from the palette's <em>My components</em>.</p>
      </#if>
      <#if errorTree?has_content>
      <h2>On error<@layout.uid "admin:visual.errorList"/></h2>
      <@treeRows errorTree/>
      </#if>
    </section>
    </nav>
    <div class="panel">
      <#if visualProblems?has_content>
        <div class="card"><p class="error" role="alert">Not changed:</p>
          <ul class="problems"><#list visualProblems as p><li><code>${p}</code></li></#list></ul></div>
      </#if>
      <#if canEdit && mode != "source" && mode != "value" && mode != "new-source" && mode != "new-value">
      <form class="card tools" method="post" action="${appBase}/screens/${id?url}/visual/edit?node=${node?url}">
        <#if mode == "sources">
          <div class="toolbar">
            <label class="inline">Name <input name="name" placeholder="shows" style="width: 140px"></label>
            <label class="inline">Address <input name="url" placeholder="https://api.tvmaze.com/shows" style="width: 320px"></label>
            <button name="op" value="add-source">Add data source</button>
          </div>
          <p class="muted help">Bind to it as <code>{{name.field}}</code>; a key goes into the server's .env and here as <code>{{secret.NAME}}</code>.</p>
        <#elseif mode == "values">
          <div class="toolbar">
            <label class="inline">Name <input name="name" placeholder="volume" style="width: 130px"></label>
            <label class="inline">Default <input name="default" value="40" style="width: 80px"></label>
            <label class="inline">Min <input name="min" value="0" style="width: 70px"></label>
            <label class="inline">Max <input name="max" value="100" style="width: 70px"></label>
            <button name="op" value="add-value">Add screen value</button>
          </div>
          <p class="muted help">On-device reactive values: control them with a <code>slider</code> or turn on <strong>Animate</strong> inside the value's form. Read as <code>{{values.name}}</code>.</p>
        <#else>
        <div class="toolbar" style="margin-bottom: 0">
          <label class="inline">Add <@typeSelect/></label>
          <#if mode == "component">
            <button name="op" value="add-after">after this</button>
            <#if isContainer><button name="op" value="add-inside">inside</button></#if>
          <#elseif mode == "list">
            <button name="op" value="add-end">to this list</button>
          <#else>
            <button name="op" value="add-end">to the screen</button>
          </#if>
        </div>
        </#if>
      </form>
      </#if>
      <#if mode != "list" && mode != "sources" && mode != "values">
      <div class="card">
        <#if mode == "source" || mode == "value" || mode == "new-source" || mode == "new-value">
          <p style="margin-top: 0"><a href="${appBase}/screens/${id?url}/visual?node=">← Back to Screen</a></p>
        </#if>
        <div class="card-head">
          <div class="card-title">
            <h2>${nodeLabel}<@layout.uid "admin:visual.panel.${mode}"/></h2>
            <#if componentLink?has_content><a class="component-link" href="${componentLink}" title="Open this component's settings">Edit component</a><@layout.uid "admin:visual.panel.component.link"/></#if>
          </div>
          <#if canEdit && (mode == "component" || mode == "source" || mode == "value")>
          <details class="menu">
            <summary aria-label="Actions for ${nodeLabel}">⋯</summary>
            <div class="menu-list">
              <form class="tools" method="post" action="${appBase}/screens/${id?url}/visual/edit?node=${node?url}" style="margin: 0">
                <#if mode == "component">
                  <button name="op" value="duplicate">Duplicate</button>
                  <button name="op" value="delete" class="danger" data-confirm="Delete ${nodeLabel}? You can undo this with Ctrl+Z.">Delete</button>
                <#elseif mode == "source">
                  <button name="op" value="delete-source" class="danger" data-confirm="Delete data source ${nodeLabel}? You can undo this with Ctrl+Z.">Delete this data source</button>
                <#else>
                  <button name="op" value="delete-value" class="danger" data-confirm="Delete value ${nodeLabel}? You can undo this with Ctrl+Z.">Delete this value</button>
                </#if>
              </form>
            </div>
          </details>
          </#if>
        </div>
        <form class="panel-form" method="post" action="${appBase}/screens/${id?url}/visual?node=${node?url}">
          <fieldset class="plain"<#if !canEdit> disabled</#if>>
            <#if mode == "new-value" || mode == "new-source">
            <div class="field">
              <label for="f-__name">Name <span class="required" title="required">*</span></label>
              <input id="f-__name" name="__name" value="${newName}" placeholder="<#if mode == 'new-value'>volume<#else>shows</#if>" required>
              <span class="muted help">Letters, digits and _ (starting with a letter).</span>
            </div>
            </#if>
            <#include "_form.ftl">
          </fieldset>
          <#if canEdit && (mode == "new-value" || mode == "new-source")><button type="submit">Add</button></#if>
          <#if canEdit && mode != "new-value" && mode != "new-source"><p class="muted help" id="autosave-status" role="status" style="margin: 12px 0 0; min-height: 1.4em"></p></#if>
        </form>
      </div>
      <#if canEdit && mode == "component" && (componentType == "image" || componentType == "icon")>
      <div class="card" id="image-ai">
        <h2 style="margin-top: 0">AI image generator<@layout.uid "admin:visual.image-ai"/></h2>
        <#if hasImageAi!false>
        <div id="image-ai-panel" data-generate-url="${appBase}/media/generate">
          <div id="image-ai-preview" class="ai-image-preview" hidden>
            <img id="image-ai-thumb" alt="Generated image preview">
          </div>
          <label for="image-ai-prompt" style="margin-top: 0">Describe the image</label>
          <textarea id="image-ai-prompt" class="ai-prompt"
            placeholder="e.g. Minimalist sunny mountain illustration with warm gradient sky, flat vector style…"></textarea>
          <div class="toolbar" style="margin-top: 8px; margin-bottom: 0">
            <button type="button" id="image-ai-generate">Generate image</button>
            <span id="image-ai-status" class="muted help" role="status">Generated images are stored on this server and inserted into URL automatically.</span>
          </div>
        </div>
        <#else>
        <p class="muted" style="margin: 0">AI image generation is not configured. Set up an image model in <a href="/admin/agents#ai">Agents</a>.</p>
        </#if>
      </div>
      </#if>
      <#if mode == "screen">
      <#if canEdit>
      <div class="card" id="screen-ai">
        <h2 style="margin-top: 0">AI screen assistant<@layout.uid "admin:visual.screen-ai"/></h2>
        <#if hasAi!false>
        <div id="screen-ai-chat" data-id="${id}" data-chat-url="${appBase}/screens/${id?url}/visual/ai/chat"
             data-undo-url="${appBase}/screens/${id?url}/visual/ai/undo">
          <div id="screen-ai-messages" class="ai-messages" aria-live="polite"></div>
          <div id="screen-ai-image-preview" class="ai-image-preview" hidden>
            <img id="screen-ai-image-thumb" alt="Selected inspiration image">
            <button type="button" id="screen-ai-image-remove" class="chip">Remove image</button>
          </div>
          <label for="screen-ai-prompt">Describe the screen <span class="muted">(Enter to send · paste an image directly)</span></label>
          <textarea id="screen-ai-prompt" class="ai-prompt"
            placeholder="e.g. Create a show details screen with a poster, rating, summary, and an episodes list…"></textarea>
          <div class="toolbar" style="margin-top: 8px; margin-bottom: 0">
            <button type="button" id="screen-ai-send">Generate screen</button>
            <label class="chip" style="display: inline-flex; align-items: center; gap: 6px; margin: 0; padding: 5px 10px; border: 1px solid var(--line); border-radius: 6px; background: var(--bg); cursor: pointer; font-weight: 400; font-size: 14px">
              📎 Inspiration image
              <input type="file" id="screen-ai-image" accept="image/png,image/jpeg,image/webp" hidden>
            </label>
            <button type="button" id="screen-ai-clear" class="chip">Clear chat</button>
            <span id="screen-ai-status" class="muted help" role="status">AI changes are saved as a draft; they are never published automatically.</span>
          </div>
        </div>
        <#else>
        <p class="muted" style="margin: 0">AI is not configured. Set up Ollama or an OpenAI-compatible provider in <a href="/admin/agents#ai">Agents</a>.</p>
        </#if>
      </div>
      </#if>
      <div class="card">
        <div class="card-head">
          <h2>Screen values<@layout.uid "admin:visual.values"/></h2>
          <#if canEdit><a class="btn-link" href="${appBase}/screens/${id?url}/visual?node=values.__new__">+ Add value</a></#if>
        </div>
        <p class="muted help" style="margin: 0">On-device reactive values for sliders and automatic animations. Read as <code>{{values.name}}</code>.</p>
        <#if screenValues?has_content>
        <div class="item-list">
          <#list screenValues as v>
          <a class="item-row" href="${appBase}/screens/${id?url}/visual?node=${v.path?url}">
            <span class="item-main">
              <code class="item-name">${v.name}</code>
              <span class="item-badge">${v.badge}</span>
              <span class="item-meta">${v.summary}</span>
            </span>
            <span class="item-chevron" aria-hidden="true">›</span>
          </a>
          </#list>
        </div>
        <#else>
        <p class="muted help" style="margin: 12px 0 0">No screen values yet.</p>
        </#if>
      </div>
      <div class="card">
        <div class="card-head">
          <h2>Data sources<@layout.uid "admin:visual.sources"/></h2>
          <#if canEdit><a class="btn-link" href="${appBase}/screens/${id?url}/visual?node=data.__new__">+ Add data source</a></#if>
        </div>
        <p class="muted help" style="margin: 0">APIs this screen reads as <code>{{name.field}}</code>.</p>
        <#if sources?has_content>
        <div class="item-list">
          <#list sources as s>
          <a class="item-row" href="${appBase}/screens/${id?url}/visual?node=${s.path?url}">
            <span class="item-main">
              <code class="item-name">${s.name}</code>
              <span class="item-meta">${s.summary}</span>
            </span>
            <span class="item-chevron" aria-hidden="true">›</span>
          </a>
          </#list>
        </div>
        <#else>
        <p class="muted help" style="margin: 12px 0 0">No data sources yet.</p>
        </#if>
      </div>
      </#if>
      <#if canEdit && mode != "source" && mode != "value" && mode != "new-source" && mode != "new-value">
      <div class="card">
        <button type="button" hx-get="${appBase}/screens/${id?url}/visual/fields?node=${node?url}" hx-target="#data-fields" hx-indicator="#data-fields">Show fields from the data</button>
        <p class="muted help" id="picker-hint">Click a text field above, then a field below: its <code>{{binding}}</code> is inserted there.</p>
        <div id="data-fields"></div>
      </div>
      </#if>
      <#elseif mode == "sources">
      <div class="card"><h2 style="margin-top: 0">${nodeLabel}<@layout.uid "admin:visual.panel.sources"/></h2>
        <p class="muted">The APIs this screen reads. Add one above, then select it in the tree to set headers, timeout and caching.</p></div>
      <#elseif mode == "values">
      <div class="card"><h2 style="margin-top: 0">${nodeLabel}<@layout.uid "admin:visual.panel.values"/></h2>
        <p class="muted">Reactive numbers that live on the phone. Add one above, then select it in the tree to set its range or configure automatic animation (mode &amp; easing dropdowns).</p></div>
      <#else>
      <div class="card"><h2 style="margin-top: 0">${nodeLabel}<@layout.uid "admin:visual.panel.list"/></h2>
        <p class="muted">A list of components. Add one above, or select a component in the tree.</p></div>
      </#if>
    </div>
    <#if phone>
    <aside class="phone" aria-label="Phone preview">
      <div class="preview-controls">
        <@layout.previewTheme "#screen-phone-img"/>
        <button type="button" class="chip" id="preview-interactive-btn" aria-pressed="false" title="Interactive Wasm preview (yschimke/rc-players)">▶ Interactive</button>
        <@layout.uid "admin:visual.phone"/>
      </div>
      <div id="phone-static-stage" class="phone-stage">
        <#-- T-087: the app's native toolbar and bottom navigation (not in the RC document), drawn here. -->
        <div id="phone-topbar" class="phone-topbar" data-chrome-url="${appBase}/screens/${id?url}/phone-chrome.json" hidden></div>
        <div class="phone-canvas">
          <img id="screen-phone-img" src="${appBase}/screens/${id?url}/phone.png"
            alt="The saved screen as the app draws it on a phone">
          <div id="phone-overlay" class="phone-overlay"
            data-layout-url="${appBase}/screens/${id?url}/phone-layout.json"
            data-visual-base="${appBase}/screens/${id?url}/visual?node="
            data-selected="${node}"
            hidden>
            <div id="phone-selected" class="phone-selected" hidden></div>
            <div id="phone-hover" class="phone-hover" hidden></div>
            <div id="phone-tip" class="phone-tip" hidden></div>
          </div>
        </div>
        <div id="phone-tabs" class="phone-tabs" hidden></div>
      </div>
      <div id="phone-interactive-stage" class="phone-stage phone-interactive-stage"
        data-rc-url="${appBase}/screens/${id?url}/preview.rc" hidden>
        <div id="phone-interactive-topbar" class="phone-topbar" hidden></div>
        <div id="phone-interactive-host" class="phone-interactive-host"></div>
        <div id="phone-interactive-tabs" class="phone-tabs" hidden></div>
      </div>
      <div id="phone-interactive-status" class="phone-interactive-status muted" hidden></div>
      <p id="phone-static-help" class="muted help">Drawn by the app's own player from the saved draft. Updates on every save. Click a component on the phone to select it (click again to select its container).
        <#if componentType?has_content>The selected component has a pink frame (preview only, not saved).</#if></p>
    </aside>
    </#if>
  </div>

  <details id="code-card" class="code-card">
  <summary><h2 id="json-editor">Code<@layout.uid "admin:visual.code"/></h2>
    <span class="muted">the whole screen as JSON and Remote Compose</span></summary>
  <form id="screen-json-form" class="card" method="post" action="${appBase}/screens/${id?url}">
    <div class="toolbar" role="tablist" aria-label="Code view">
      <button type="button" id="tab-json" class="chip" role="tab" aria-selected="true">JSON</button>
      <button type="button" id="tab-rc" class="chip" role="tab" aria-selected="false"
        hx-post="${appBase}/screens/${id?url}/describe" hx-include="#json" hx-target="#rc-output">Remote Compose</button>
    </div>
    <div id="json-pane">
      <label for="json">Screen JSON <span class="muted">(<a href="https://github.com/ljarka/compose-cast/blob/main/docs/screen-json-format.md">format</a>)</span></label>
      <textarea id="json" name="json" spellcheck="false" data-code="json" data-tree-link="1"<#if node?has_content> data-code-select="${node}"</#if><#if canEdit>
        hx-post="${appBase}/screens/${id?url}/validate" hx-trigger="input changed delay:400ms" hx-target="#problems"<#else> readonly</#if>>${json}</textarea>
      <div id="problems" aria-live="polite"><#include "_problems.ftl"></div>
    </div>
    <div id="rc-output" hidden></div>
    <#if canEdit>
      <button type="submit">Save draft</button>
      <button type="submit" formaction="${appBase}/screens/${id?url}/publish">Publish</button>
      <button type="submit" formaction="${appBase}/screens/${id?url}/preview">Preview on phone</button>
    </#if>
  </form>
  </details>

  <h2 id="history">History<@layout.uid "admin:visual.history"/></h2>
  <div class="card">
    <table>
      <thead><tr><th>Version</th><th>Published</th><th>By</th><th></th></tr></thead>
      <tbody>
      <#if hasDraft!false>
        <tr>
          <td>Draft <span class="status status-draft">draft</span></td>
          <td><time datetime="${draftUpdatedAtIso}" title="${draftUpdatedAtExact}">${draftUpdatedAt}</time></td>
          <td class="muted">unpublished</td>
          <td><#if canEdit>
            <form method="post" action="${appBase}/screens/${id?url}/draft/revert" style="display:inline;margin:0">
              <button type="submit" class="danger" style="margin:0">Revert</button>
            </form>
          </#if></td>
        </tr>
      </#if>
      <#list history as h>
        <tr<#if h?index gte 10> class="history-older" hidden</#if>>
          <td><a href="${appBase}/screens/${id?url}/revisions/${h.revision?c}">#${h.revision?c}</a><#if h?is_first> <span class="status status-published">published</span></#if></td>
          <td><time datetime="${h.publishedAtIso}" title="${h.publishedAtExact}">${h.publishedAt}</time></td>
          <td>${h.publishedBy}</td>
          <td><#if canEdit && !h?is_first>
            <form method="post" action="${appBase}/screens/${id?url}/rollback" style="display:inline;margin:0">
              <input type="hidden" name="revision" value="${h.revision?c}">
              <button type="submit" style="margin:0">Roll back to this</button>
            </form>
            <form method="post" action="${appBase}/screens/${id?url}/revisions/${h.revision?c}/delete" style="display:inline;margin:0">
              <button type="submit" class="danger" style="margin:0">Remove</button>
            </form>
          </#if></td>
        </tr>
      <#else>
        <tr><td colspan="4" class="muted">Never published.</td></tr>
      </#list>
      </tbody>
    </table>
    <#if history?size gt 10>
      <#assign olderCount = history?size - 10>
      <div style="margin-top: 10px">
        <button type="button" class="chip" id="history-toggle" aria-expanded="false" data-more="${olderCount?c}" style="margin: 0">Show ${olderCount?c} older <#if olderCount == 1>version<#else>versions</#if></button>
      </div>
      <script>
        (function () {
          const btn = document.getElementById("history-toggle");
          if (!btn) return;
          const more = Number(btn.dataset.more || 0);
          const labelMore = "Show " + more + " older " + (more === 1 ? "version" : "versions");
          btn.addEventListener("click", function () {
            const expanded = btn.getAttribute("aria-expanded") === "true";
            const next = !expanded;
            document.querySelectorAll("tr.history-older").forEach(function (tr) { tr.hidden = !next; });
            btn.setAttribute("aria-expanded", String(next));
            btn.textContent = next ? "Show fewer" : labelMore;
          });
        })();
      </script>
    </#if>
  </div>
  <#if canEdit>
  <form id="move-form" method="post" action="${appBase}/screens/${id?url}/visual/edit?node=${node?url}" hidden>
    <input type="hidden" name="op" value="move-to">
    <input type="hidden" name="from" id="move-from">
    <input type="hidden" name="target" id="move-target">
    <input type="hidden" name="position" id="move-position">
  </form>
  </#if>
</main>
<@layout.jsonEditor/>
<script>
  // T-031 W3 field picker: remember the last text field of the property form, insert a chip's
  // binding at its cursor. No library (tech stack: small vanilla JS islands).
  (function () {
    let last = null;
    document.addEventListener("focusin", function (e) {
      if (e.target.closest(".panel-form") && e.target.matches("input:not([type=checkbox]):not([type=number]), textarea")) last = e.target;
    });
    // Code card: collapsed unless opened before (remembered), asked for (#json-editor) or showing problems.
    (function () {
      const card = document.getElementById("code-card");
      if (!card) return;
      const key = "composecast.codeOpen";
      let remembered = null;
      try { remembered = localStorage.getItem(key); } catch (e) {}
      if (remembered === "1" || location.hash === "#json-editor" || document.querySelector("#problems .error")) card.open = true;
      function remember(open) { try { localStorage.setItem(key, open ? "1" : "0"); } catch (e) {} }
      // "toggle" fires asynchronously: also store on the click, before a quick navigation can drop it.
      card.querySelector("summary").addEventListener("click", function () { remember(!card.open); });
      card.addEventListener("toggle", function () { remember(card.open); });
      document.querySelectorAll('a[href="#json-editor"]').forEach(function (a) {
        a.addEventListener("click", function () { card.open = true; });
      });
    })();
    document.addEventListener("click", function (e) {
      if (e.target.id === "tab-json" || e.target.id === "tab-rc") {
        const showRc = e.target.id === "tab-rc";
        document.getElementById("json-pane").hidden = showRc;
        document.getElementById("rc-output").hidden = !showRc;
        document.getElementById("tab-json").setAttribute("aria-selected", String(!showRc));
        document.getElementById("tab-rc").setAttribute("aria-selected", String(showRc));
        return;
      }
      const chip = e.target.closest("[data-binding]");
      if (!chip) return;
      if (!last) { document.getElementById("picker-hint").classList.add("error"); return; }
      if (last.dataset.pathList) { // a repeat's Items is a path, not text with {{bindings}}
        last.value = chip.dataset.binding.replace(/^\{\{\s*|\s*\}\}$/g, "");
        last.focus();
        return;
      }
      const text = chip.dataset.binding, start = last.selectionStart ?? last.value.length, end = last.selectionEnd ?? start;
      last.value = last.value.slice(0, start) + text + last.value.slice(end);
      last.focus();
      last.setSelectionRange(start + text.length, start + text.length);
    });
    const tree = document.querySelector(".tree");
    // Collapsible tree levels, like a file explorer. Collapsed paths are remembered per screen in
    // localStorage; the selected node's ancestors are always expanded so the selection stays visible.
    if (tree) {
      const rows = Array.from(tree.querySelectorAll(".tree-row"));
      const storeKey = "composecast.tree.collapsed." + tree.dataset.screen;
      let collapsed;
      try { collapsed = new Set(JSON.parse(localStorage.getItem(storeKey) || "[]")); } catch (err) { collapsed = new Set(); }
      const selected = tree.querySelector(".tree-row > a.selected");
      const selectedPath = selected ? selected.parentElement.dataset.node : null;
      const known = new Set(rows.filter(r => r.querySelector(".tree-toggle")).map(r => r.dataset.node));
      collapsed.forEach(p => {
        if (!known.has(p) || (selectedPath && selectedPath.startsWith(p + "."))) collapsed.delete(p);
      });
      function render() {
        let hideBelow = Infinity;
        rows.forEach(r => {
          const depth = Number(r.dataset.depth);
          if (depth <= hideBelow) hideBelow = Infinity;
          r.hidden = depth > hideBelow;
          const isCollapsed = collapsed.has(r.dataset.node);
          r.classList.toggle("collapsed", isCollapsed);
          const t = r.querySelector(".tree-toggle");
          if (t) {
            t.textContent = isCollapsed ? "▸" : "▾";
            t.setAttribute("aria-expanded", String(!isCollapsed));
            t.setAttribute("aria-label", t.getAttribute("aria-label").replace(/^(Collapse|Expand)/, isCollapsed ? "Expand" : "Collapse"));
          }
          if (!r.hidden && isCollapsed) hideBelow = Math.min(hideBelow, depth);
        });
        try { localStorage.setItem(storeKey, JSON.stringify(Array.from(collapsed))); } catch (err) { /* private mode */ }
      }
      tree.addEventListener("click", function (e) {
        const all = e.target.closest("button.tree-all");
        if (all) {
          if (all.dataset.collapse === "true") known.forEach(p => collapsed.add(p)); else collapsed.clear();
          render();
          return;
        }
        const toggle = e.target.closest("button.tree-toggle");
        if (!toggle) return;
        e.preventDefault();
        const row = toggle.parentElement;
        const path = row.dataset.node;
        const collapse = !collapsed.has(path);
        // Alt+click applies the same state to every level below, like Finder / VS Code.
        const targets = e.altKey ? [path].concat(Array.from(known).filter(p => p.startsWith(path + "."))) : [path];
        targets.forEach(p => { if (collapse) collapsed.add(p); else collapsed.delete(p); });
        render();
      });
      render();
    }
    const moveForm = document.getElementById("move-form");
    if (tree && moveForm) {
      let dragged = null;
      let overLink = null;
      let dropPos = null;
      function clearDrop() {
        if (overLink) overLink.classList.remove("drop-before", "drop-after", "drop-inside");
        overLink = null;
        dropPos = null;
      }
      tree.addEventListener("dragstart", function (e) {
        const a = e.target.closest("a[draggable=true]");
        if (!a) return;
        dragged = a.dataset.path;
        a.classList.add("dragging");
        e.dataTransfer.effectAllowed = "move";
        e.dataTransfer.setData("text/plain", dragged);
      });
      tree.addEventListener("dragend", function () {
        tree.querySelectorAll(".dragging").forEach(el => el.classList.remove("dragging"));
        dragged = null;
        clearDrop();
      });
      tree.addEventListener("dragover", function (e) {
        if (!dragged) return;
        const a = e.target.closest("a[data-path]");
        if (!a) { clearDrop(); return; }
        const target = a.dataset.path;
        if (target === dragged || target.startsWith(dragged + ".")) { clearDrop(); return; }
        e.preventDefault();
        e.dataTransfer.dropEffect = "move";
        let pos;
        if (a.dataset.list === "true") {
          pos = "inside";
        } else {
          const rect = a.getBoundingClientRect();
          const y = (e.clientY - rect.top) / rect.height;
          pos = a.dataset.container === "true"
            ? (y < 0.25 ? "before" : y > 0.75 ? "after" : "inside")
            : (y < 0.5 ? "before" : "after");
        }
        if (overLink !== a || dropPos !== pos) {
          clearDrop();
          overLink = a;
          dropPos = pos;
          a.classList.add("drop-" + pos);
        }
      });
      tree.addEventListener("dragleave", function (e) {
        if (!tree.contains(e.relatedTarget)) clearDrop();
      });
      tree.addEventListener("drop", function (e) {
        e.preventDefault();
        if (!dragged || !overLink || !dropPos) return;
        document.getElementById("move-from").value = dragged;
        document.getElementById("move-target").value = overLink.dataset.path;
        document.getElementById("move-position").value = dropPos;
        clearDrop();
        saveScroll();
        moveForm.submit();
      });
    }
    function saveScroll() {
      sessionStorage.setItem("composecast.scrollY", String(window.scrollY));
      sessionStorage.setItem("composecast.scrollPath", location.pathname);
    }
    if (!location.hash && sessionStorage.getItem("composecast.scrollPath") === location.pathname) {
      const y = sessionStorage.getItem("composecast.scrollY");
      sessionStorage.removeItem("composecast.scrollY");
      if (y !== null) window.scrollTo(0, Number(y));
    }
    document.addEventListener("click", function (e) {
      if (e.target.closest(".tree a")) saveScroll();
    });
    document.addEventListener("submit", function (e) {
      if (e.target.closest(".editor")) saveScroll();
    });

    // Auto-save unsaved edits in the visual property form (debounced while editing, plus immediately on navigation/publish).
    let activePanelForm = null;
    let statusEl = null;
    let dirty = false;
    let savingPromise = null;
    let timer = null;
    const phoneImg = document.querySelector(".phone img");
    const jsonTextarea = document.getElementById("json");
    const screenJsonForm = document.getElementById("screen-json-form");

    function bindActivePanel() {
      const form = document.querySelector(".panel-form");
      const isNew = form && (form.action.includes("node=values.__new__") || form.action.includes("node=data.__new__"));
      activePanelForm = (form && !isNew) ? form : null;
      statusEl = document.getElementById("autosave-status");
      dirty = false;
      clearTimeout(timer);
    }
    bindActivePanel();

    function setStatus(text, isError) {
      if (!statusEl) return;
      statusEl.textContent = text;
      statusEl.className = isError ? "error help" : "muted help";
    }
    function scheduleSave(delayMs) {
      if (!activePanelForm) return;
      dirty = true;
      setStatus("Unsaved changes…", false);
      clearTimeout(timer);
      timer = setTimeout(() => { flushDirty(false); }, delayMs);
    }
    document.addEventListener("input", function (e) {
      if (activePanelForm && activePanelForm.contains(e.target)) scheduleSave(600);
    });
    document.addEventListener("change", function (e) {
      if (activePanelForm && activePanelForm.contains(e.target)) scheduleSave(50);
    });
    document.addEventListener("click", function (e) {
      if (activePanelForm && e.target.closest("[data-binding]") && last && activePanelForm.contains(last)) scheduleSave(200);
    });
    async function flushDirty(submitOnError = true) {
      clearTimeout(timer);
      const panelForm = activePanelForm;
      if (!panelForm) return true;
      while (dirty || savingPromise) {
        if (savingPromise) {
          const ok = await savingPromise;
          if (!ok) return false;
          continue;
        }
        dirty = false;
        setStatus("Saving…", false);
        const run = (async () => {
          const res = await fetch(panelForm.action, {
            method: "POST",
            headers: { "Accept": "application/json" },
            body: new URLSearchParams(new FormData(panelForm)),
          });
          if (res.status === 422) {
            dirty = true;
            if (submitOnError) {
              panelForm.submit();
            } else {
              // The 422 page lists what the server refused: show it, not just "invalid".
              const page = new DOMParser().parseFromString(await res.text(), "text/html");
              const problems = [...page.querySelectorAll(".panel .problems li")].map((li) => li.textContent.trim());
              setStatus(problems.length ? "Not saved: " + problems.join("; ") : "Invalid value — fix highlighted fields", true);
            }
            return false;
          }
          if (!res.ok) {
            dirty = true;
            setStatus("Save failed — try again", true);
            return false;
          }
          const savedJson = await res.text();
          if (jsonTextarea) jsonTextarea.value = savedJson;
          const canUndoHeader = res.headers.get("X-Composecast-Can-Undo");
          const canRedoHeader = res.headers.get("X-Composecast-Can-Redo");
          const undoBtn = document.getElementById("visual-undo");
          const redoBtn = document.getElementById("visual-redo");
          if (undoBtn && canUndoHeader !== null) undoBtn.disabled = canUndoHeader !== "true";
          if (redoBtn && canRedoHeader !== null) redoBtn.disabled = canRedoHeader !== "true";
          setStatus("Saved", false);
          if (phoneImg) {
            const base = (phoneImg.dataset.baseSrc || phoneImg.src).split("?")[0];
            const theme = window.composeCastPreviewTheme ? window.composeCastPreviewTheme(phoneImg) : "light";
            const extra = phoneImg.dataset.previewQuery ? "&" + phoneImg.dataset.previewQuery : "";
            phoneImg.src = base + "?theme=" + theme + extra + "&t=" + Date.now();
          }
          if (window.composeCastReloadInteractive) window.composeCastReloadInteractive();
          if (window.composeCastReloadPhoneChrome) window.composeCastReloadPhoneChrome();
          return true;
        })();
        savingPromise = run;
        let ok;
        try {
          ok = await run;
        } catch (err) {
          dirty = true;
          setStatus("Save failed — try again", true);
          return false;
        } finally {
          savingPromise = null;
        }
        if (!ok) return false;
      }
      return true;
    }
    window.composeCastVisualFlush = flushDirty;

    // Swap only .panel + tree selection + #phone-selected when switching nodes so the preview stays put.
    let selectSeq = 0;
    async function selectNodeInPlace(url, pushHistory = true) {
      if ((dirty || savingPromise) && !(await flushDirty())) return;
      const seq = ++selectSeq;
      let res;
      try {
        res = await fetch(url, { headers: { "X-Requested-With": "composecast-panel" } });
      } catch (_) {
        location.href = url;
        return;
      }
      if (!res.ok || seq !== selectSeq) {
        if (!res.ok) location.href = url;
        return;
      }
      const html = await res.text();
      if (seq !== selectSeq) return;
      const doc = new DOMParser().parseFromString(html, "text/html");
      const nextPanel = doc.querySelector(".panel");
      const curPanel = document.querySelector(".panel");
      // Fall back to full navigation for special panels with dedicated page scripts (screen AI, image AI, new-item forms).
      if (!nextPanel || !curPanel || nextPanel.querySelector("#image-ai-panel, #screen-ai-panel") ||
          nextPanel.querySelector(".panel-form[action*='__new__']")) {
        location.href = url;
        return;
      }
      const imported = document.importNode(nextPanel, true);
      curPanel.replaceWith(imported);
      bindActivePanel();
      <#if canEdit>if (window.htmx) window.htmx.process(imported);</#if>
      if (window.composeCastEnhanceColors) window.composeCastEnhanceColors(imported);

      const parsedUrl = new URL(url, location.origin);
      const nextNode = parsedUrl.searchParams.get("node") || "";
      document.querySelectorAll(".tree a.selected").forEach((a) => a.classList.remove("selected"));
      document.querySelectorAll(".tree a").forEach((a) => {
        const aUrl = new URL(a.href, location.origin);
        if ((aUrl.searchParams.get("node") || "") === nextNode) a.classList.add("selected");
      });
      if (pushHistory) history.pushState({ url: parsedUrl.href }, "", parsedUrl.href);
      if (window.composeCastSelectPreviewNode) window.composeCastSelectPreviewNode(nextNode);
    }
    window.composeCastSelectNode = selectNodeInPlace;
    window.addEventListener("popstate", function () {
      if (location.pathname.endsWith("/visual")) selectNodeInPlace(location.href, false);
    });

    document.addEventListener("click", async function (e) {
      const link = e.target.closest(".tree a, .item-row, a[href*='/visual?node=']");
      if (link && !e.metaKey && !e.ctrlKey && !e.shiftKey && !e.altKey && e.button === 0) {
        const targetUrl = new URL(link.href, location.origin);
        if (targetUrl.origin === location.origin && targetUrl.pathname === location.pathname) {
          e.preventDefault();
          await selectNodeInPlace(targetUrl.href, true);
          return;
        }
        if (dirty || savingPromise) {
          e.preventDefault();
          saveScroll();
          if (await flushDirty()) location.href = link.href;
          return;
        }
      }
      const btn = e.target.closest("button[form='screen-json-form'][formaction], #screen-json-form button[type='submit']");
      if (btn && (dirty || savingPromise)) {
        e.preventDefault();
        if (await flushDirty()) {
          if (screenJsonForm && screenJsonForm.requestSubmit) {
            screenJsonForm.requestSubmit(btn);
          } else {
            const f = document.createElement("form");
            f.method = "POST";
            f.action = btn.getAttribute("formaction") || screenJsonForm.action;
            document.body.appendChild(f);
            f.submit();
          }
        }
      }
    });
    document.addEventListener("submit", async function (e) {
      const submitter = e.submitter;
      if (submitter && submitter.dataset && submitter.dataset.confirm && !window.confirm(submitter.dataset.confirm)) {
        e.preventDefault();
        return;
      }
      if (activePanelForm && e.target === activePanelForm) { dirty = false; return; }
      if ((dirty || savingPromise) && (e.target.closest(".tools") || e.target.classList.contains("undo-form"))) {
        e.preventDefault();
        if (await flushDirty()) {
          if (submitter && e.target.requestSubmit) e.target.requestSubmit(submitter);
          else e.target.submit();
        }
      }
    });
    // T-070: Ctrl+Z / Cmd+Z (undo) and Ctrl+Shift+Z / Cmd+Shift+Z / Ctrl+Y (redo) outside text inputs.
    document.addEventListener("keydown", function (e) {
      if (!(e.ctrlKey || e.metaKey) || e.altKey) return;
      const target = e.target;
      if (target && (target.matches("input, textarea, select") || target.isContentEditable || target.closest(".CodeMirror"))) {
        return;
      }
      const key = e.key.toLowerCase();
      const isRedo = (key === "z" && e.shiftKey) || (key === "y" && !e.shiftKey);
      const isUndo = key === "z" && !e.shiftKey;
      if (!isUndo && !isRedo) return;
      const btn = document.getElementById(isRedo ? "visual-redo" : "visual-undo");
      if (!btn || btn.disabled) return;
      e.preventDefault();
      saveScroll();
      if (btn.form && btn.form.requestSubmit) btn.form.requestSubmit(btn);
      else if (btn.form) btn.form.submit();
    });
  })();
</script>
<#if phone>
<script>
  // T-087: the toolbar and bottom navigation the app draws around the screen (ADR 0061), from
  // phone-chrome.json (saved draft, else live); reloaded after every save like the phone image.
  (function () {
    const topbar = document.getElementById("phone-topbar");
    const tabs = document.getElementById("phone-tabs");
    if (!topbar || !tabs) return;
    // The static frame and the interactive (Wasm) frame both draw the bars.
    const topbars = [...document.querySelectorAll(".phone-stage .phone-topbar")];
    const tabBars = [...document.querySelectorAll(".phone-stage .phone-tabs")];
    const stages = [...document.querySelectorAll(".phone-stage")];
    function applyTheme(theme) { stages.forEach((stage) => { stage.dataset.chromeTheme = theme; }); }
    const themeImg = document.getElementById("screen-phone-img");
    applyTheme(window.composeCastPreviewTheme && themeImg ? window.composeCastPreviewTheme(themeImg) : "light");
    document.addEventListener("composecast:preview-theme", (e) => { if (e.detail && e.detail.theme) applyTheme(e.detail.theme); });
    const svgNs = "http://www.w3.org/2000/svg";
    function icon(item, cls) {
      const box = document.createElement("span");
      box.className = cls;
      box.title = item.label;
      if (item.path || item.icon) {
        const svg = document.createElementNS(svgNs, "svg");
        svg.setAttribute("viewBox", "0 0 24 24");
        svg.setAttribute("aria-label", item.label);
        const path = document.createElementNS(svgNs, "path");
        path.setAttribute("d", item.path || item.icon);
        svg.appendChild(path);
        box.appendChild(svg);
      } else {
        box.textContent = item.label; // an icon this server's catalog does not know
      }
      return box;
    }
    function renderTopbar(bar, chrome) {
      bar.replaceChildren();
      bar.hidden = !chrome.toolbar;
      if (!chrome.toolbar) return;
      if (chrome.navigation) bar.appendChild(icon(chrome.navigation, "phone-chrome-icon"));
      const title = document.createElement("span");
      title.className = "phone-topbar-title";
      title.textContent = chrome.title;
      bar.appendChild(title);
      chrome.actions.forEach((action) => bar.appendChild(icon(action, "phone-chrome-icon")));
    }
    function renderTabs(bar, chrome) {
      bar.replaceChildren();
      bar.hidden = chrome.tabs.length === 0;
      chrome.tabs.forEach((tab) => {
        const item = document.createElement("span");
        item.className = "phone-tab" + (tab.selected ? " selected" : "");
        item.appendChild(icon({ label: tab.label, path: tab.icon }, "phone-tab-icon"));
        const label = document.createElement("span");
        label.className = "phone-tab-label";
        label.textContent = tab.label;
        item.appendChild(label);
        bar.appendChild(item);
      });
    }
    function render(chrome) {
      topbars.forEach((bar) => renderTopbar(bar, chrome));
      tabBars.forEach((bar) => renderTabs(bar, chrome));
      document.dispatchEvent(new CustomEvent("composecast:phone-chrome"));
    }
    window.composeCastReloadPhoneChrome = async function () {
      try {
        const res = await fetch(topbar.dataset.chromeUrl + "?t=" + Date.now(), { credentials: "same-origin" });
        if (res.ok) render(await res.json()); // an invalid draft keeps the last chrome
      } catch (e) { /* offline: keep the last chrome */ }
    };
    window.composeCastReloadPhoneChrome();
  })();
</script>
<script>
  // T-069: click-to-select & hover overlay on the phone preview (works for editors and viewers).
  (function () {
    const phoneOverlay = document.getElementById("phone-overlay");
    const phoneImg = document.getElementById("screen-phone-img");
    if (!phoneOverlay || !phoneImg) return;
    const selectedBox = document.getElementById("phone-selected");
    const hoverBox = document.getElementById("phone-hover");
    const tip = document.getElementById("phone-tip");
    const layoutUrl = phoneOverlay.dataset.layoutUrl;
    const visualBase = phoneOverlay.dataset.visualBase;
    let selectedPath = phoneOverlay.dataset.selected || "";
    let layout = null;
    let fetchSeq = 0;

    function placeBox(box, hit) {
      const leftPct = (hit.l / layout.width) * 100;
      const topPct = (hit.t / layout.height) * 100;
      const widthPct = ((hit.r - hit.l) / layout.width) * 100;
      const heightPct = ((hit.b - hit.t) / layout.height) * 100;
      box.style.left = leftPct + "%";
      box.style.top = topPct + "%";
      box.style.width = widthPct + "%";
      box.style.height = heightPct + "%";
      box.hidden = false;
      return { leftPct, topPct, heightPct };
    }

    function renderSelected(scrollTo) {
      if (!selectedBox) return;
      const node = layout && selectedPath ? layout.nodes.find((n) => n.path === selectedPath) : null;
      if (!node) { selectedBox.hidden = true; return; }
      placeBox(selectedBox, node);
      if (scrollTo && phoneStage) {
        const boxTop = selectedBox.offsetTop;
        const boxBottom = boxTop + selectedBox.offsetHeight;
        const viewTop = phoneStage.scrollTop;
        const viewBottom = viewTop + phoneStage.clientHeight;
        if (boxTop < viewTop) {
          phoneStage.scrollTo({ top: Math.max(0, boxTop - 16), behavior: "smooth" });
        } else if (boxBottom > viewBottom) {
          phoneStage.scrollTo({ top: Math.max(0, boxBottom - phoneStage.clientHeight + 16), behavior: "smooth" });
        }
      }
    }

    async function loadLayout() {
      const seq = ++fetchSeq;
      const theme = window.composeCastPreviewTheme ? window.composeCastPreviewTheme(phoneImg) : "light";
      try {
        const res = await fetch(layoutUrl + "?theme=" + encodeURIComponent(theme));
        if (!res.ok || seq !== fetchSeq) return;
        const data = await res.json();
        if (seq !== fetchSeq) return;
        layout = data && data.width > 0 && data.height > 0 && Array.isArray(data.nodes) && data.nodes.length ? data : null;
        phoneOverlay.hidden = !layout;
        renderSelected();
      } catch (_) {
        // Layout is optional: keep the static phone image working.
      }
    }

    function hitsAt(clientX, clientY) {
      if (!layout) return [];
      const rect = phoneOverlay.getBoundingClientRect();
      if (!rect.width || !rect.height) return [];
      const px = ((clientX - rect.left) / rect.width) * layout.width;
      const py = ((clientY - rect.top) / rect.height) * layout.height;
      const hits = [];
      const seen = new Set();
      for (let i = layout.nodes.length - 1; i >= 0; i--) {
        const n = layout.nodes[i];
        if (px >= n.l && px <= n.r && py >= n.t && py <= n.b && !seen.has(n.path)) {
          seen.add(n.path);
          hits.push(n);
        }
      }
      return hits;
    }

    function hideHover() {
      hoverBox.hidden = true;
      tip.hidden = true;
    }

    const phoneStage = document.getElementById("phone-static-stage");
    let dragStartY = 0;
    let dragStartScroll = 0;
    let pointerDown = false;
    let didDrag = false;

    phoneOverlay.addEventListener("pointerdown", function (e) {
      if (e.button !== 0 || !phoneStage) return;
      pointerDown = true;
      didDrag = false;
      dragStartY = e.clientY;
      dragStartScroll = phoneStage.scrollTop;
    });

    phoneOverlay.addEventListener("pointermove", function (e) {
      if (pointerDown && phoneStage) {
        const dy = e.clientY - dragStartY;
        if (!didDrag && Math.abs(dy) > 5) {
          didDrag = true;
          phoneStage.classList.add("dragging");
          hideHover();
        }
        if (didDrag) {
          phoneStage.scrollTop = dragStartScroll - dy;
          return;
        }
      }
      const hit = hitsAt(e.clientX, e.clientY)[0];
      if (!hit) { hideHover(); return; }
      const { leftPct, topPct, heightPct } = placeBox(hoverBox, hit);
      tip.textContent = hit.type;
      tip.style.left = Math.min(leftPct, 65) + "%";
      if (topPct > 5) {
        tip.style.top = Math.max(0, topPct - 3.2) + "%";
      } else {
        tip.style.top = Math.min(95, topPct + heightPct + 0.6) + "%";
      }
      tip.hidden = false;
    });

    function endDrag() {
      pointerDown = false;
      if (phoneStage) phoneStage.classList.remove("dragging");
    }
    window.addEventListener("pointerup", endDrag);
    window.addEventListener("pointercancel", endDrag);
    phoneOverlay.addEventListener("pointerleave", hideHover);

    window.composeCastSelectPreviewNode = function (path) {
      selectedPath = path || "";
      phoneOverlay.dataset.selected = selectedPath;
      renderSelected(true);
    };

    phoneOverlay.addEventListener("click", async function (e) {
      if (didDrag) { didDrag = false; return; }
      const hits = hitsAt(e.clientX, e.clientY);
      if (!hits.length) return;
      const currentIdx = selectedPath ? hits.findIndex((h) => h.path === selectedPath) : -1;
      const target = currentIdx >= 0 && hits.length > 1 ? hits[(currentIdx + 1) % hits.length] : hits[0];
      const nextUrl = visualBase + encodeURIComponent(target.path);
      if (window.composeCastSelectNode) {
        await window.composeCastSelectNode(nextUrl, true);
      } else {
        selectedPath = target.path;
        renderSelected();
        if (window.composeCastVisualFlush && !(await window.composeCastVisualFlush())) return;
        sessionStorage.setItem("composecast.scrollY", String(window.scrollY));
        sessionStorage.setItem("composecast.scrollPath", location.pathname);
        location.href = nextUrl;
      }
    });

    phoneImg.addEventListener("load", loadLayout);
    loadLayout();

    // Interactive Wasm preview (yschimke/rc-players): lazy-loaded on demand when "Interactive" is toggled.
    const interactiveBtn = document.getElementById("preview-interactive-btn");
    const staticStage = document.getElementById("phone-static-stage");
    const staticHelp = document.getElementById("phone-static-help");
    const interactiveStage = document.getElementById("phone-interactive-stage");
    const interactiveHost = document.getElementById("phone-interactive-host");
    const interactiveStatus = document.getElementById("phone-interactive-status");
    const RC_CMP_SCRIPT = "/admin/rc-player/${rcPlayerVersion}/rc-cmp-player.js";
    let interactiveActive = false;
    let interactivePlayer = null;
    let scriptPromise = null;

    function setInteractiveStatus(text, isError) {
      if (!interactiveStatus) return;
      interactiveStatus.textContent = text;
      interactiveStatus.className = "phone-interactive-status " + (isError ? "error" : "muted");
      interactiveStatus.hidden = !interactiveActive;
    }

    function ensureRcCmpScript() {
      if (window.RcCmp) return Promise.resolve();
      if (scriptPromise) return scriptPromise;
      scriptPromise = new Promise(function (resolve, reject) {
        const s = document.createElement("script");
        s.src = RC_CMP_SCRIPT;
        s.async = true;
        s.onload = function () { window.RcCmp ? resolve() : reject(new Error("RcCmp unavailable")); };
        s.onerror = function () { scriptPromise = null; reject(new Error("Failed to load rc-players Wasm bundle")); };
        document.head.appendChild(s);
      });
      return scriptPromise;
    }

    function currentTheme() {
      return window.composeCastPreviewTheme ? window.composeCastPreviewTheme(phoneImg) : "light";
    }

    function loadInteractiveDoc() {
      if (!interactivePlayer || !interactiveStage) return;
      const url = interactiveStage.dataset.rcUrl + "?t=" + Date.now();
      setInteractiveStatus("Updating interactive preview…", false);
      interactivePlayer.loadFromUrl(url).then(function () {
        if (interactiveActive) setInteractiveStatus("Interactive (rc-players Wasm) · scroll & tap", false);
      }).catch(function (err) {
        if (err && err.name === "AbortError") return;
        setInteractiveStatus("Interactive error: " + (err && err.message ? err.message : err), true);
      });
    }

    async function startInteractive() {
      interactiveActive = true;
      interactiveBtn.setAttribute("aria-pressed", "true");
      staticStage.hidden = true;
      if (staticHelp) staticHelp.hidden = true;
      interactiveStage.hidden = false;
      setInteractiveStatus("Loading interactive Wasm player…", false);
      try {
        await ensureRcCmpScript();
        if (!interactiveActive) return;
        const w = Math.max(240, Math.round(interactiveHost.clientWidth || 280));
        const h = interactivePlayerHeight(w);
        const density = Number((w / 411).toFixed(4));
        if (!interactivePlayer) {
          interactivePlayer = window.RcCmp.createPlayer(interactiveHost, {
            // 3D operations are opt-in in this player (model3d, T-105).
            playerUrl: "/admin/rc-player/${rcPlayerVersion}/index.html?extensions=3d",
            width: w,
            height: h,
            density: density,
            theme: currentTheme(),
            lenient: true,
            onEvent: function (msg) {
              if (!interactiveActive || !msg) return;
              const name = msg.name || msg.action || msg.type || "";
              if (name) setInteractiveStatus("Action: " + name, false);
            },
          });
        } else {
          interactivePlayer.setTheme(currentTheme()).catch(function () {});
        }
        loadInteractiveDoc();
      } catch (err) {
        setInteractiveStatus("Interactive error: " + (err && err.message ? err.message : err), true);
      }
    }

    // T-087/T-088: the toolbar and tabs take their place on the phone, as in the app: the player gets
    // the phone's height (411×914 dp) minus the bars drawn around it.
    function interactivePlayerHeight(w) {
      const bars = [...interactiveStage.querySelectorAll(".phone-topbar, .phone-tabs")]
        .filter((bar) => !bar.hidden).reduce((sum, bar) => sum + bar.offsetHeight, 0);
      return Math.max(200, Math.round((w * 914) / 411) - bars);
    }

    function stopInteractive() {
      interactiveActive = false;
      interactiveBtn.setAttribute("aria-pressed", "false");
      interactiveStage.hidden = true;
      if (interactiveStatus) interactiveStatus.hidden = true;
      staticStage.hidden = false;
      if (staticHelp) staticHelp.hidden = false;
    }

    if (interactiveBtn && interactiveStage && interactiveHost) {
      interactiveBtn.addEventListener("click", function () {
        if (interactiveActive) stopInteractive(); else startInteractive();
      });
      document.addEventListener("composecast:preview-theme", function (e) {
        if (interactiveActive && interactivePlayer && e.detail && e.detail.theme) {
          interactivePlayer.setTheme(e.detail.theme).catch(function () {});
        }
      });
      window.composeCastReloadInteractive = function () {
        if (interactiveActive && interactivePlayer) loadInteractiveDoc();
      };
      // A save that shows or hides a bar changes the room left for the screen: start the player again.
      let lastBars = null;
      document.addEventListener("composecast:phone-chrome", function () {
        const bars = [...interactiveStage.querySelectorAll(".phone-topbar, .phone-tabs")].map((b) => b.hidden).join();
        const changed = lastBars !== null && bars !== lastBars;
        lastBars = bars;
        if (changed && interactiveActive && interactivePlayer) {
          if (interactivePlayer.destroy) interactivePlayer.destroy();
          interactivePlayer = null;
          interactiveHost.replaceChildren();
          startInteractive();
        }
      });
    }
  })();
</script>
</#if>
<#if canEdit && mode == "screen" && (hasAi!false)>
<script src="${appBase}/screens/${id?url}/visual/ai.js" defer></script>
</#if>
<#if canEdit && mode == "component" && (componentType == "image" || componentType == "icon") && (hasImageAi!false)>
<script>
  (function () {
    const panel = document.getElementById('image-ai-panel');
    if (!panel) return;
    const promptEl = document.getElementById('image-ai-prompt');
    const btn = document.getElementById('image-ai-generate');
    const status = document.getElementById('image-ai-status');
    const previewWrap = document.getElementById('image-ai-preview');
    const previewImg = document.getElementById('image-ai-thumb');
    const urlInput = document.getElementById('f-url');
    const altInput = document.getElementById('f-alt');
    let busy = false;

    function syncPreview(url) {
      if (url && url.startsWith('/media/')) {
        previewImg.src = '${appBase}/media/' + encodeURIComponent(url.slice('/media/'.length));
        previewWrap.hidden = false;
      } else if (url && url.startsWith('${appBase}/media/')) {
        previewImg.src = url;
        previewWrap.hidden = false;
      }
    }
    if (urlInput) syncPreview(urlInput.value);

    async function generate() {
      if (busy) return;
      const text = (promptEl.value || '').trim();
      if (!text) return;
      busy = true;
      btn.disabled = true;
      status.textContent = 'Generating image…';
      status.className = 'muted help';
      try {
        const res = await fetch(panel.dataset.generateUrl, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ prompt: text }),
        });
        const data = await res.json();
        if (!res.ok || data.error) {
          status.textContent = data.error || ('Image generation failed (HTTP ' + res.status + ')');
          status.className = 'error help';
          return;
        }
        if (urlInput) {
          urlInput.value = data.url;
          urlInput.dispatchEvent(new Event('change', { bubbles: true }));
        }
        if (altInput && !altInput.value.trim()) {
          altInput.value = text.slice(0, 120);
          altInput.dispatchEvent(new Event('change', { bubbles: true }));
        }
        syncPreview(data.previewUrl || data.url);
        status.textContent = 'Image generated and saved to URL.';
        status.className = 'ok help';
      } catch (err) {
        status.textContent = 'Image generation failed: ' + err.message;
        status.className = 'error help';
      } finally {
        busy = false;
        btn.disabled = false;
      }
    }
    btn.addEventListener('click', generate);
    promptEl.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        generate();
      }
    });
  })();
</script>
</#if>
</@layout.page>

<#-- Outline rows (ScreenTree): ▾/▸ toggles, drag sources and list targets. -->
<#macro treeRows rows>
  <#list rows as t>
        <#assign hasKids = t?has_next && rows[t?index + 1].depth gt t.depth>
        <div class="tree-row" data-depth="${t.depth}" data-node="${t.path}" style="padding-left: ${t.depth * 16}px"><#if hasKids><button type="button" class="tree-toggle" aria-expanded="true" aria-label="Collapse ${t.type?has_content?then(t.type, t.label)}" title="Collapse / expand (Alt+click: all levels below)">▾</button><#else><span class="tree-toggle-spacer"></span></#if><a href="${appBase}/screens/${id?url}/visual?node=${t.path?url}"
           <#if canEdit><#if t.type?has_content>draggable="true" data-path="${t.path}" data-container="${t.isContainer?c}"<#elseif t.isList>data-path="${t.path}" data-list="true"</#if></#if>
           class="<#if !t.type?has_content>tree-list</#if><#if t.path == node> selected</#if>"<#if t.path == node> aria-current="true"</#if>><#if t.type?has_content><code>${t.type}<#if t.component?has_content> (${t.component})</#if></code> <span class="muted">${t.label}</span><#else>${t.label}</#if></a></div>
  </#list>
</#macro>
