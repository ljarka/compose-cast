<#import "_layout.ftl" as layout>
<#-- T-057 component designer (ADR 0034): an SVG artboard edited by designer.js; every change is saved as the draft (debounced) and checked by the server like the JSON editor. -->
<@layout.page title=title user=user role=role>
<style>
  .designer { display: grid; grid-template-columns: 220px minmax(0, 1fr) 280px; gap: 16px; align-items: start;
    max-width: 1500px; margin: 16px auto; padding: 0 16px; }
  .designer .card { padding: 12px; }
  .designer h2 { font-size: 14px; text-transform: uppercase; letter-spacing: .04em; color: var(--muted); margin: 0 0 8px; }
  .tools { display: flex; flex-wrap: wrap; gap: 5px; margin-bottom: 8px; align-items: center; }
  .tools-end { margin-left: auto; display: flex; flex-wrap: wrap; gap: 5px; align-items: center; }
  .tools button:not(.ui-id-btn) { display: inline-flex; align-items: center; justify-content: center; gap: 4px; margin: 0; padding: 5px 9px; font-size: 13px; background: var(--card); color: var(--fg); border: 1px solid var(--line); }
  .tools select { padding: 4px 8px; font-size: 13px; }
  .tools button:not(.ui-id-btn) svg { width: 15px; height: 15px; display: block; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
  .tools button.active { background: var(--accent); color: var(--on-accent); border-color: var(--accent); }
  .tools .sep { width: 1px; height: 22px; background: var(--line); margin: 0 3px; }
  /* Outside the canvas: plain. The canvas (the svg) draws its own checkerboard. */
  .stage { background: var(--bg); border: 1px solid var(--line); border-radius: 8px; padding: 32px; overflow: auto; }
  .stage svg { display: block; margin: 0 auto; overflow: visible; user-select: none; touch-action: none; }
  .layers { list-style: none; margin: 0; padding: 2px; max-height: 50vh; overflow: auto; }
  .layers li { display: flex; gap: 6px; align-items: center; padding: 4px 6px; border-radius: 6px; cursor: pointer; font-size: 14px; }
  .layers li.selected { box-shadow: inset 0 0 0 2px var(--accent); background: var(--bg); }
  .layers li .name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .layers-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
  .layers-head label.toggle { margin: 0; font-size: 13px; font-weight: 400; text-transform: none; letter-spacing: 0; }
  .layers li .layer-params { display: flex; gap: 3px; flex: 0 1 auto; min-width: 0; overflow: hidden; }
  .layers li .layer-params code { font-size: 11px; padding: 0 4px; border-radius: 4px; background: #FF2D9B; color: #fff; white-space: nowrap; }
  .layers li.hidden .name { opacity: .45; text-decoration: line-through; }
  .layer-actions button { margin: 0; padding: 4px 10px; background: var(--card); color: var(--fg); border: 1px solid var(--line); }
  .layers button, .props button.small { margin: 0; padding: 0 6px; font-size: 13px; background: transparent; color: var(--accent); border: 1px solid var(--line); }
  .layer-actions { display: flex; gap: 6px; margin-top: 8px; flex-wrap: wrap; }
  .props label { margin: 8px 0 2px; font-size: 13px; }
  .props input, .props select, .props textarea { width: 100%; padding: 4px 6px; font: 14px system-ui, sans-serif; color: inherit;
    background: var(--bg); border: 1px solid var(--line); border-radius: 6px; }
  .props textarea { min-height: 70px; font-family: ui-monospace, Menlo, monospace; font-size: 12px; }
  .props .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 0 8px; }
  .props .color { display: flex; gap: 6px; align-items: center; }
  .props .color input[type=color] { width: 36px; flex: 0 0 36px; padding: 0; height: 30px; }
  .props .color details.cc-picker > summary { height: 30px; }
  .props .color.top { align-items: flex-start; }
  .props .color > textarea, .props .color > input { flex: 1; min-width: 0; }
  /* The params button: braces like {{params.x}}, as the color chip shows a color. */
  .param-picker-button { font: 700 13px ui-monospace, SFMono-Regular, Menlo, monospace; color: #FF2D9B; letter-spacing: -1px; }
  details.param-picker[data-disabled="true"] > summary { color: var(--muted); }
  details.param-picker[data-disabled="true"] { cursor: not-allowed; }
  .props .check { display: flex; gap: 6px; align-items: center; margin-top: 8px; font-size: 14px; }
  .props .check input { width: auto; }
  .props .hint { font-size: 12px; color: var(--muted); margin: 2px 0 0; }
  /* Design | Params are tabs, not buttons (owner 2026-12-06): an underlined bar, the active tab joins the line. */
  .designer-tabs { gap: 0; margin-bottom: 12px; border-bottom: 1px solid var(--line); align-items: flex-end; }
  .designer-tabs button.tab { margin: 0 0 -1px; padding: 8px 18px; font-size: 14px; font-weight: 500; background: transparent;
    color: var(--muted); border: 0; border-bottom: 3px solid transparent; border-radius: 6px 6px 0 0; cursor: pointer; }
  .designer-tabs button.tab:hover { color: var(--fg); background: var(--bg); }
  .designer-tabs button.tab[aria-selected="true"] { color: var(--accent); border-bottom-color: var(--accent); font-weight: 600; }
  .designer-tabs button.tab:focus-visible { outline: 2px solid var(--accent); outline-offset: -2px; }
  .designer-tabs .ui-id-btn { align-self: center; }
  .size-fields { display: grid; grid-template-columns: repeat(3, minmax(0, 160px)); gap: 0 8px; margin-bottom: 8px; }
  .size-fields label { margin-top: 0; }
  .size-fields .size-hint { grid-column: 1 / -1; }
  .width-mode { display: flex; gap: 4px; }
  .width-mode button.chip { flex: 1; margin: 0; padding: 4px 8px; font-size: 13px; }
  .width-mode button.chip[aria-pressed="true"] { background: var(--accent); color: var(--on-accent); border-color: var(--accent); }
  /* Each param is its own card (owner 2026-12-06: the list ran together): tinted, separated, a header bar with the name. */
  .params-head { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; flex-wrap: wrap; margin-top: 16px; }
  .params-head h2 { margin: 0; }
  .params-usage { font-size: 13px; color: var(--muted); }
  .params-usage code { color: #FF2D9B; font-size: 12px; user-select: all; }
  .param { background: var(--bg); border: 1px solid var(--line); border-radius: 8px; padding: 0 10px 10px; margin: 10px 0; }
  .param-head { margin: 0 -10px 4px; padding: 6px 10px; border-bottom: 1px solid var(--line); border-radius: 8px 8px 0 0; background: var(--card); }
  .param-name code { font-size: 13px; padding: 1px 6px; border-radius: 4px; background: #FF2D9B; color: #fff; }
  /* The params the selected layer uses (owner 2026-12-06): framed like the selection on the phone. */
  .param.used { border-color: #FF2D9B; box-shadow: 0 0 0 1px #FF2D9B; }
  .param-head { display: flex; justify-content: space-between; align-items: center; gap: 6px; }
  .param-name { font-size: 14px; overflow-wrap: anywhere; }
  #status { font-size: 14px; min-height: 1.5em; }
  #problems li { color: var(--error); font-size: 14px; }
  .phone-preview img { width: 100%; border-radius: 12px; border: 1px solid var(--line); }
  @media (max-width: 1100px) { .designer { grid-template-columns: 1fr; } }
  .designer-code { margin-top: 24px; }
  .designer-code textarea:not(.ai-prompt) { min-height: 420px; }
  .designer-code pre { margin: 0; max-height: 70vh; overflow: auto; font: 13px/1.45 ui-monospace, SFMono-Regular, Menlo, monospace; }
</style>
<div style="max-width: 1500px; margin: 16px auto 0; padding: 0 16px">
  <p style="margin: 0"><a href="${appBase}/components">← Components</a> · <a href="#ai">AI</a> · <a href="#code">Code</a> · <a href="#history">History</a> · <a href="${appBase}/components/${id?url}">JSON editor</a></p>
  <div class="editor-head" style="margin: 8px 0">
    <h1><code>${id}</code> <span class="status status-${status}">${status}</span> <span class="muted" style="font-size: 16px">Designer</span><@layout.uid "admin:designer.header"/></h1>
    <#if notice?has_content><span class="ok header-notice" role="status">${notice}</span></#if>
  </div>
  <#if canEdit>
  <div class="toolbar" style="margin-bottom: 12px">
    <form method="post" action="${appBase}/components/${id?url}/publish" id="publish-form" style="display:inline;margin:0"><input type="hidden" name="from" value="design"><input type="hidden" name="json" id="publish-json"><button type="submit">Publish</button></form>
    <span class="muted">Publish makes the current draft live for screens.</span>
  </div>
  </#if>
</div>
<div class="designer" id="designer" data-id="${id}" data-can-edit="${canEdit?c}">
  <aside>
    <div class="card">
      <div class="layers-head">
        <h2>Layers<@layout.uid "admin:designer.layers"/></h2>
        <label class="toggle" title="Layers list the params they use; on the canvas, elements that use params are framed"><input type="checkbox" id="show-params"> Show params<@layout.uid "admin:designer.showParams"/></label>
      </div>
      <ul class="layers" id="layers"></ul>
      <div class="layer-actions">
        <button type="button" data-cmd="up" title="Bring forward">▲</button>
        <button type="button" data-cmd="down" title="Send backward">▼</button>
        <button type="button" data-cmd="duplicate" title="Duplicate (Ctrl+D)">⧉</button>
        <button type="button" data-cmd="delete" title="Delete (Del)">✕</button>
      </div>
    </div>
  </aside>
  <section>
    <div class="toolbar designer-tabs" role="tablist" aria-label="Designer view">
      <button type="button" id="tab-design" class="tab" role="tab" aria-selected="true" aria-controls="pane-design">Design</button>
      <button type="button" id="tab-params" class="tab" role="tab" aria-selected="false" aria-controls="pane-params">Params</button>
      <@layout.uid "admin:designer.tabs"/>
    </div>
    <div id="pane-design" role="tabpanel" aria-labelledby="tab-design">
    <div class="tools" aria-label="Artboard controls">
      <#if canEdit>
      <div class="tools" id="size-presets" role="group" aria-label="Component size presets" style="margin: 0">
        <span class="muted" style="font-size: 12px; margin-right: 2px">Size<@layout.uid "admin:designer.size"/></span>
        <#list sizePresets as p>
        <button type="button" data-preset-w="${p.width?c}" data-preset-h="${p.height?c}" title="${p.label}: ${p.hint}">${p.icon} ${p.label}</button>
        </#list>
        <span id="size-readout" class="muted" style="font-size: 12px; margin-left: 4px"></span>
      </div>
      </#if>
      <div class="tools-end">
        <label class="muted" style="margin: 0; font-weight: 400; font-size: 12px">Zoom <select id="zoom"><option value="1">100%</option><option value="1.5">150%</option><option value="2" selected>200%</option><option value="3">300%</option></select></label>
        <button type="button" id="artboard-theme" title="Preview Light / Dark colors on the artboard">☀ Light</button>
      </div>
    </div>
    <div class="props size-fields" id="size-props" aria-label="Component size"></div>
    <div class="tools" id="tools" style="margin-bottom: 12px">
      <button type="button" data-tool="select" title="Select and move (V)">↖ Select</button>
      <button type="button" data-tool="rect" title="Rectangle (R)">▭ Rect</button>
      <button type="button" data-tool="ellipse" title="Ellipse (O)">◯ Ellipse</button>
      <button type="button" data-tool="line" title="Line (L)">╱ Line</button>
      <button type="button" data-tool="pen" title="Pen (P): click for a corner, press and drag for a curve (Alt: break the handles); click the first point to close, Enter or Esc to finish, Backspace removes the last point">✎ Pen</button>
      <button type="button" data-tool="text" title="Text (T)">T Text</button>
      <button type="button" data-tool="tap" title="Tap area: an invisible area that runs an action (A)">☝ Tap area</button>
      <div class="tools-end">
        <button type="button" data-cmd="import-svg" title="Paste an SVG icon (path elements)">⇪ SVG</button>
        <span class="sep"></span>
        <button type="button" data-cmd="undo" title="Undo (Ctrl+Z)" aria-label="Undo"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5a5.5 5.5 0 0 1-5.5 5.5H11"/></svg></button>
        <button type="button" data-cmd="redo" title="Redo (Ctrl+Shift+Z)" aria-label="Redo"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="m15 14 5-5-5-5"/><path d="M20 9H9.5A5.5 5.5 0 0 0 4 14.5A5.5 5.5 0 0 0 9.5 20H13"/></svg></button>
      </div>
    </div>
    <div class="stage" id="stage"></div>
    </div>
    <div id="pane-params" role="tabpanel" aria-labelledby="tab-params" hidden>
      <div class="card">
        <h2>Component<@layout.uid "admin:designer.component"/></h2>
        <div class="props" id="component-props"></div>
        <div class="params-head">
          <h2>Params<@layout.uid "admin:designer.params"/></h2>
          <span class="params-usage" title="Put this in a text, color or action (or pick it with the {{ }} button) to use the value set on each screen">Usage <code>{{params.name}}</code></span>
        </div>
        <div class="props" id="component-params"></div>
      </div>
    </div>
    <div id="status" aria-live="polite"></div>
    <ul id="problems" aria-live="polite"></ul>
    <p class="muted" style="font-size: 13px">The checkerboard is the canvas: the space the component takes on the screen. Its height is the height on the phone; its width follows the place the screen gives it (the screen width, a grid cell), and each element keeps its <em>anchor</em>. The component has no background of its own: squares show through, so draw a rectangle for one. Sizes are dp. Texts and colors can use <code>{{params.name}}</code> or <code>{{brand.primaryColor}}</code>. Every change is saved as the draft; screens use the component after <strong>Publish</strong>.</p>
<div data-pane="design"><#assign aiMode = "design"><#assign aiUid = "admin:designer.ai"><#include "_ai_chat.ftl"></div>
<#-- Collapsed like the screen editor's Code card, so the editor does not take the page (owner 2026-12-06). -->
<details id="code-card" class="designer-code code-card">
  <summary><h2 id="code">Code<@layout.uid "admin:designer.code"/></h2>
    <span class="muted">the component as JSON and its compiled Remote Compose</span></summary>
  <div class="card">
    <div class="toolbar" role="tablist" aria-label="Code view">
      <button type="button" id="tab-json" class="chip" role="tab" aria-selected="true">JSON</button>
      <button type="button" id="tab-rc" class="chip" role="tab" aria-selected="false">Remote Compose</button>
    </div>
    <div id="code-json-pane">
      <label for="code-json">Component JSON <span class="muted">(<a href="https://github.com/ljarka/compose-cast/blob/main/docs/screen-json-format.md#custom-components-t-049-adr-0033">format</a>; follows the artboard, and edits here redraw it)</span></label>
      <textarea id="code-json" spellcheck="false" data-code="json"<#if !canEdit> readonly</#if>></textarea>
      <p id="code-status" class="muted" aria-live="polite"></p>
    </div>
    <div id="code-rc-pane" hidden>
      <p class="muted">The Remote Compose JSON the server compiled from the last saved design (read only).</p>
      <pre><code id="code-rc"></code></pre>
    </div>
  </div>
</details>
<div class="designer-code">
  <h2 id="history">History<@layout.uid "admin:designer.history"/></h2>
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
            <form method="post" action="${appBase}/components/${id?url}/draft/revert" style="display:inline;margin:0">
              <input type="hidden" name="from" value="design">
              <button type="submit" class="danger" style="margin:0">Revert</button>
            </form>
          </#if></td>
        </tr>
      </#if>
      <#list history as h>
        <tr>
          <td><a href="${appBase}/components/${id?url}/revisions/${h.revision?c}">#${h.revision?c}</a><#if h?is_first> <span class="status status-published">published</span></#if></td>
          <td><time datetime="${h.publishedAtIso}" title="${h.publishedAtExact}">${h.publishedAt}</time></td>
          <td>${h.publishedBy}</td>
          <td><#if canEdit && !h?is_first>
            <form method="post" action="${appBase}/components/${id?url}/rollback" style="display:inline;margin:0">
              <input type="hidden" name="revision" value="${h.revision?c}">
              <input type="hidden" name="from" value="design">
              <button type="submit" style="margin:0">Roll back to this</button>
            </form>
            <form method="post" action="${appBase}/components/${id?url}/revisions/${h.revision?c}/delete" style="display:inline;margin:0">
              <input type="hidden" name="from" value="design">
              <button type="submit" class="danger" style="margin:0">Remove</button>
            </form>
          </#if></td>
        </tr>
      <#else>
        <tr><td colspan="4" class="muted">Never published.</td></tr>
      </#list>
      </tbody>
    </table>
  </div>
</div>
  </section>
  <aside>
    <div class="card">
      <h2>Properties<@layout.uid "admin:designer.properties"/></h2>
      <div class="props" id="props"><p class="muted">Select a layer.</p></div>
    </div>
    <#if phoneImage>
    <div class="card phone-preview" style="margin-top: 16px">
      <h2>On the phone<@layout.uid "admin:designer.phone"/></h2>
      <@layout.previewTheme "#phone"/>
      <img id="phone" src="${appBase}/components/${id?url}/phone.png" alt="The saved draft drawn by the app's player">
      <p class="hint muted" style="font-size: 12px">Drawn by the app's own player after each save.</p>
    </div>
    </#if>
  </aside>
</div>

<script type="application/json" id="definition">${json?no_esc}</script>
<script type="application/json" id="brand">${brand?no_esc}</script>
<@layout.jsonEditor/>
<script>
  // Code card: collapsed unless opened before (remembered) or asked for (#code), like the screen editor.
  (function () {
    const card = document.getElementById("code-card");
    const key = "composecast.componentCodeOpen";
    let remembered = null;
    try { remembered = localStorage.getItem(key); } catch (e) {}
    if (remembered === "1" || location.hash === "#code") card.open = true;
    function remember(open) { try { localStorage.setItem(key, open ? "1" : "0"); } catch (e) {} }
    card.querySelector("summary").addEventListener("click", function () { remember(!card.open); });
    card.addEventListener("toggle", function () { remember(card.open); });
    document.querySelectorAll('a[href="#code"]').forEach(function (a) {
      a.addEventListener("click", function () { card.open = true; });
    });
  })();
</script>
<script src="${appBase}/components/designer.js"></script>
<#if canEdit && (hasAi!false)><script src="${appBase}/components/component-ai.js"></script></#if>
</@layout.page>
