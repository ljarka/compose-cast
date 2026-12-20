<#-- uid: copyable AI reference ID icon button next to headings when debug mode is enabled in Settings. -->
<#macro uid id><#if debugMode!false><button type="button" class="ui-id-btn" data-ui-id="${id}" title="Copy AI reference ID: ${id}" aria-label="Copy ID ${id}"><svg class="icon-link" viewBox="0 0 16 16" aria-hidden="true"><path d="M6.5 9.5l3-3M5 7.5L3.6 8.9a2.5 2.5 0 0 0 3.5 3.5L8.5 11M11 8.5l1.4-1.4a2.5 2.5 0 0 0-3.5-3.5L7.5 5"/></svg><svg class="icon-ok" viewBox="0 0 16 16" aria-hidden="true"><path d="M3.5 8.5l3 3 6-7"/></svg></button></#if></#macro>
<#-- previewTheme: single Light/Dark toggle button bound to a preview <img> element by CSS selector. -->
<#macro previewTheme target><div class="preview-theme" role="group" aria-label="Preview theme" data-preview-target="${target}"><button type="button" class="chip preview-theme-toggle" data-preview-toggle="true" data-preview-mode="dark" aria-pressed="false" aria-label="Switch preview to dark mode" title="Switch preview to dark mode">🌙</button></div></#macro>
<#-- jsonEditor: CodeMirror for every <textarea data-code="json"> on the page (ADR 0037); put it after the textareas. -->
<#macro jsonEditor><#include "_json_editor.ftl"></#macro>
<#-- logo: the compose-cast app icon (app-shell ic_launcher_foreground on the Preview app's #243447 frame):
     a ripple medallion on a slate tile. brandIcon: action icons drawn in the same style and palette. -->
<#macro logo size=30><svg class="cc-logo" width="${size}" height="${size}" viewBox="12 12 84 84" role="img" aria-label="compose-cast"><rect x="12" y="12" width="84" height="84" rx="20" fill="#243447"/><circle cx="54" cy="54" r="33" fill="#FFFFFF"/><circle cx="54" cy="54" r="30" fill="#243447"/><circle cx="54" cy="54" r="25" fill="none" stroke="#38B2AC" stroke-width="2.6"/><circle cx="54" cy="54" r="18" fill="none" stroke="#29A8DF" stroke-width="3.2"/><circle cx="54" cy="54" r="11" fill="none" stroke="#7AE5E0" stroke-width="3.6"/><circle cx="54" cy="54" r="4.8" fill="#FFFFFF"/></svg></#macro>
<#macro brandIcon name><svg class="cc-icon" width="38" height="38" viewBox="0 0 48 48" aria-hidden="true"><rect width="48" height="48" rx="11" fill="#243447"/><#if name == "templates"><rect x="9" y="13" width="15" height="25" rx="3" fill="none" stroke="#38B2AC" stroke-width="2"/><rect x="17" y="9" width="15" height="25" rx="3" fill="#243447" stroke="#29A8DF" stroke-width="2"/><rect x="25" y="13" width="15" height="25" rx="3" fill="#243447" stroke="#FFFFFF" stroke-width="2.2"/><rect x="28" y="17" width="9" height="3" rx="1.5" fill="#7AE5E0"/><rect x="28" y="23" width="9" height="6" rx="1.5" fill="#29A8DF"/><rect x="28" y="31" width="6" height="2.4" rx="1.2" fill="#38B2AC"/><#elseif name == "components"><circle cx="17" cy="18" r="7" fill="none" stroke="#7AE5E0" stroke-width="2.6"/><rect x="26" y="11" width="13" height="13" rx="3" fill="none" stroke="#29A8DF" stroke-width="2.6"/><path d="M17 27 L24.5 39 L9.5 39 Z" fill="none" stroke="#38B2AC" stroke-width="2.6" stroke-linejoin="round"/><circle cx="32.5" cy="33" r="4.5" fill="#FFFFFF"/></#if></svg></#macro>
<#-- page: the HTML page. With `user` (logged-in pages) a header with navigation and logout; with htmx=true HTMX 2.0.11 (ADR 0012: CDN + integrity hash). -->
<#macro page title user="" role="" htmx=false>
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>${title} · compose-cast admin</title>
  <link rel="icon" type="image/svg+xml" href="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='12 12 84 84'%3E%3Crect x='12' y='12' width='84' height='84' rx='20' fill='%23243447'/%3E%3Ccircle cx='54' cy='54' r='33' fill='%23fff'/%3E%3Ccircle cx='54' cy='54' r='30' fill='%23243447'/%3E%3Ccircle cx='54' cy='54' r='25' fill='none' stroke='%2338B2AC' stroke-width='2.6'/%3E%3Ccircle cx='54' cy='54' r='18' fill='none' stroke='%2329A8DF' stroke-width='3.2'/%3E%3Ccircle cx='54' cy='54' r='11' fill='none' stroke='%237AE5E0' stroke-width='3.6'/%3E%3Ccircle cx='54' cy='54' r='4.8' fill='%23fff'/%3E%3C/svg%3E">
  <script>(function(){try{var t=localStorage.getItem("composecast.adminTheme");if(t!=="dark"&&t!=="light")t=matchMedia("(prefers-color-scheme: dark)").matches?"dark":"light";document.documentElement.dataset.theme=t;}catch(e){}})();</script>
  <style>
    /* Visual language „granat + piasek" (ADR 0043, supersedes the teal-accent note): warm sand / night
       navy, granat accent (never a status colour), hairline borders, radii <= 6px, mono for data and
       headings, sans for prose. --on-accent is the text color on an accent background. */
    :root { color-scheme: light; --fg: #1c2430; --bg: #f2efe6; --card: #fbf9f3; --muted: #5d6470;
            --accent: #23405e; --on-accent: #fbf9f3; --error: #b3372f; --line: #ddd6c4; --phone-bg: #fff;
            --faint: #8b9099; --line-strong: #c4bba4; --surface-2: #e9e4d6; --accent-bg: #e2e8ef;
            --ok: #2f7d4f; --warn: #9a6700;
            --mono: ui-monospace, "SF Mono", SFMono-Regular, Menlo, Consolas, monospace;
            --sans: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
    :root[data-theme="dark"] { color-scheme: dark; --fg: #e2e7ee; --bg: #10151d; --card: #171e28; --muted: #a0a9b6;
                               --accent: #7ba3cc; --on-accent: #10151d; --error: #e5736a; --line: #2b3441; --phone-bg: #141218;
                               --faint: #717a88; --line-strong: #3e4a5a; --surface-2: #1f2733; --accent-bg: #1c2a3a;
                               --ok: #5fbf83; --warn: #d9a13c; }
    @media (prefers-color-scheme: dark) {
      :root:not([data-theme="light"]) { color-scheme: dark; --fg: #e2e7ee; --bg: #10151d; --card: #171e28; --muted: #a0a9b6;
                                        --accent: #7ba3cc; --on-accent: #10151d; --error: #e5736a; --line: #2b3441; --phone-bg: #141218;
                                        --faint: #717a88; --line-strong: #3e4a5a; --surface-2: #1f2733; --accent-bg: #1c2a3a;
                                        --ok: #5fbf83; --warn: #d9a13c; }
    }
    * { box-sizing: border-box; }
    body { margin: 0; font: 15px/1.55 var(--sans); color: var(--fg); background: var(--bg); -webkit-font-smoothing: antialiased; }
    h1 { font: 700 19px/1.2 var(--mono); letter-spacing: .07em; text-transform: uppercase; display: flex; align-items: center; gap: 10px; }
    h1::before { content: ""; width: 10px; height: 10px; background: var(--accent); flex: none; }
    h2 { font: 600 13px/1.4 var(--mono); letter-spacing: .06em; text-transform: uppercase; }
    header { display: flex; justify-content: space-between; align-items: center; gap: 16px;
             padding: 12px 16px; border-bottom: 1px solid var(--line); background: var(--card); }
    a { color: var(--accent); }
    main { max-width: 720px; margin: 32px auto; padding: 0 16px; }
    .card { background: var(--card); border: 1px solid var(--line); border-radius: 6px; padding: 24px; }
    label { display: block; margin: 12px 0 4px; font: 500 10px/1.4 var(--mono); letter-spacing: .1em; text-transform: uppercase; color: var(--faint); }
    label.toggle, label.inline { font: 14px/1.5 var(--sans); letter-spacing: normal; text-transform: none; color: inherit; }
    input { width: 100%; padding: 8px 10px; font: 14px var(--mono); color: inherit; background: var(--bg);
            border: 1px solid var(--line-strong); border-radius: 4px; }
    button { margin-top: 16px; padding: 9px 16px; font: 600 12px var(--mono); letter-spacing: .06em; text-transform: uppercase;
             color: var(--on-accent); background: var(--accent); border: 0; border-radius: 4px; cursor: pointer; }
    header button { margin: 0; background: transparent; color: var(--muted); border: 1px solid var(--line-strong); }
    .error { color: var(--error); font-weight: 600; }
    .muted { color: var(--muted); }
    nav a { margin-right: 16px; color: var(--accent); text-decoration: none; font-weight: 600; }
    /* Side menu (owner 2026-11-26, like Canva): icon with its label underneath. */
    .shell { display: flex; align-items: flex-start; }
    .shell-main { flex: 1; min-width: 0; overflow-x: auto; } /* wide tables scroll here, the menu stays put */
    .rail { position: sticky; top: 0; flex: 0 0 80px; min-height: calc(100vh - 58px); display: flex; flex-direction: column;
      gap: 4px; padding: 12px 6px; background: var(--card); border-right: 1px solid var(--line); box-sizing: border-box; }
    .rail a { margin: 0; display: flex; flex-direction: column; align-items: center; gap: 4px; padding: 10px 2px 8px;
      border-radius: 6px; color: var(--muted); font: 500 10px/1.2 var(--mono); letter-spacing: .08em; text-transform: uppercase; text-decoration: none; text-align: center; }
    .rail svg { width: 24px; height: 24px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linecap: round; stroke-linejoin: round; }
    .rail a:hover { background: var(--bg); color: var(--fg); }
    .rail a[aria-current="page"] { color: var(--accent); background: var(--accent-bg); }
    @media (max-width: 760px) {
      .shell { flex-direction: column; align-items: stretch; }
      .rail { position: static; flex-direction: row; justify-content: space-around; min-height: 0; border-right: 0; border-bottom: 1px solid var(--line); }
      .rail a { flex: 1; }
    }
    .wide { max-width: 1100px; }
    table { width: 100%; border-collapse: collapse; }
    th, td { text-align: left; padding: 10px 10px; border-bottom: 1px solid var(--line); }
    th { color: var(--faint); font: 500 10px var(--mono); text-transform: uppercase; letter-spacing: .08em; }
    td a { color: var(--accent); text-decoration: none; }
    td a:hover { text-decoration: underline; }
    .status { display: inline-block; padding: 4px 8px; border-radius: 3px; font: 600 10px/1 var(--mono); letter-spacing: .09em; text-transform: uppercase;
              white-space: nowrap; background: color-mix(in srgb, currentColor 15%, transparent);
              border: 1px solid color-mix(in srgb, currentColor 28%, transparent); }
    .status-published, .status-live { color: var(--ok); } .status-draft { color: var(--warn); } .status-unpublished { color: var(--muted); }
    :root[data-theme="dark"] .status-published, :root[data-theme="dark"] .status-live { color: var(--ok); }
    :root[data-theme="dark"] .status-draft { color: var(--warn); }
    table.components-table th { white-space: nowrap; font-size: 13px; color: var(--muted); font-weight: 600; }
    table.components-table th, table.components-table td { vertical-align: top; padding: 12px 10px; }
    table.components-table .col-id { white-space: nowrap; }
    table.components-table .col-title strong { display: block; font-weight: 600; }
    table.components-table .col-title .comp-preview { display: block; margin-top: 8px; }
    table.components-table .col-title .desc { margin-top: 3px; font-size: 13px; line-height: 1.4; }
    table.components-table .col-version { white-space: nowrap; max-width: 190px; overflow: hidden; text-overflow: ellipsis; font-size: 13px; }
    table.components-table .col-published { white-space: nowrap; font-size: 13px; }
    table.components-table .col-actions { text-align: right; width: 40px; }
    .screen-pills { display: flex; flex-wrap: wrap; gap: 6px; }
    .screen-pill { display: inline-block; padding: 2px 8px; border-radius: 3px; font: 12px/1.4 var(--mono);
                   color: var(--accent); background: color-mix(in srgb, var(--accent) 12%, transparent);
                   border: 1px solid color-mix(in srgb, var(--accent) 26%, transparent); text-decoration: none; white-space: nowrap; }
    .screen-pill:hover { background: color-mix(in srgb, var(--accent) 22%, transparent); text-decoration: none; }
    .screen-pill code { font-size: 12px; }
    .author-chip { display: flex; align-items: center; gap: 6px; margin-top: 4px; }
    .author-avatar { display: inline-flex; align-items: center; justify-content: center; width: 20px; height: 20px;
                     border-radius: 50%; font-size: 11px; font-weight: 700; color: var(--accent); flex: 0 0 20px;
                     background: color-mix(in srgb, var(--accent) 16%, transparent);
                     border: 1px solid color-mix(in srgb, var(--accent) 32%, transparent); }
    .author-name { overflow: hidden; text-overflow: ellipsis; max-width: 120px; }
    .live-badge { display: inline-flex; align-items: center; gap: 5px; padding: 3px 8px; border-radius: 3px;
                  font: 600 10px/1 var(--mono); letter-spacing: .09em; text-transform: uppercase; border: 1px solid var(--line); color: var(--error); vertical-align: middle; }
    .live-dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; background: #e03131;
                animation: live-pulse 1000ms ease-in-out infinite; }
    @keyframes live-pulse { 0%, 100% { opacity: 1; transform: scale(1); } 50% { opacity: .25; transform: scale(.75); } }
    details.code-card > summary { display: flex; align-items: baseline; gap: 12px; cursor: pointer; list-style: none; }
    details.code-card > summary::-webkit-details-marker { display: none; }
    details.code-card > summary h2 { display: inline; }
    details.code-card > summary h2::before { content: "▸ "; color: var(--muted); }
    details.code-card[open] > summary h2::before { content: "▾ "; }
    details.code-card[open] > summary > .muted { display: none; }
    textarea { width: 100%; min-height: 60vh; padding: 12px; font: 14px/1.45 ui-monospace, SFMono-Regular, Menlo, monospace;
               color: inherit; background: var(--bg); border: 1px solid var(--line-strong); border-radius: 4px; tab-size: 2; }
    .problems { margin: 12px 0 0; padding-left: 20px; }
    .ok { color: var(--ok); font-weight: 600; } .warning { color: var(--warn); }
    .editor-head { display: flex; flex-wrap: wrap; align-items: baseline; gap: 6px 16px; margin: 16px 0 12px; }
    .editor-head h1 { margin: 0; }
    .header-notice { font-size: 14px; }
    .row { display: flex; gap: 12px; align-items: end; flex-wrap: wrap; }
    .row > div { flex: 1 1 200px; }
    code { font: 14px ui-monospace, SFMono-Regular, Menlo, monospace; }
    /* minmax(0, …): long unbreakable text (a data source address) must not widen the form over the tree. */
    .split { display: grid; grid-template-columns: minmax(340px, 1fr) minmax(0, 2fr); gap: 16px; align-items: start; }
    @media (max-width: 760px) { .split { grid-template-columns: 1fr; } }
    /* T-048: phone preview beside the editor; below it on narrower screens. */
    .wide.with-phone { max-width: 1440px; }
    /* The tree column starts wide enough for its tools row (Screen + Collapse all + Expand all), owner 2026-12-08. */
    .split.with-phone { grid-template-columns: minmax(340px, 1fr) minmax(0, 2fr) minmax(220px, 300px); }
    .phone { position: sticky; top: 16px; }
    /* Screens list thumbnails (the phone preview scaled down by the server). */
    td.thumb { width: 90px; padding: 8px 12px 8px 8px; }
    td.thumb img { display: block; width: 90px; height: auto; aspect-ratio: 1078 / 2399; border: 4px solid #1d1d1f;
      border-radius: 10px; background: var(--phone-bg); object-fit: cover; object-position: top; }
    td.thumb + td, td.thumb ~ td { vertical-align: middle; }
    /* Screens grid (owner 2026-11-26): rectangular cards, thumbnail left, texts stacked right. */
    .screen-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); gap: 16px; margin-top: 16px; }
    .screen-card { position: relative; display: flex; gap: 16px; align-items: stretch; padding: 14px; background: var(--card);
      border: 1px solid var(--line); border-radius: 6px; transition: border-color .15s ease; cursor: grab; }
    .screen-card:hover { border-color: var(--accent); }
    .screen-card.no-thumb { min-height: 0; }
    .screen-grid[data-sortable] .screen-card { cursor: grab; }
    .screen-grid[data-sortable] .screen-card.dragging { opacity: .45; cursor: grabbing; }
    /* The thumbnail is a small phone: the app's toolbar (T-088), the rendered screen, the app's tabs. */
    .thumb-phone { --chrome-bg: #f3f0f7; --chrome-fg: #1d1b20; --chrome-muted: #49454f; --chrome-indicator: #e2dcf0;
      display: flex; flex-direction: column; width: 90px; aspect-ratio: 1078 / 2399; box-sizing: content-box; border: 4px solid #1d1d1f;
      border-radius: 10px; overflow: hidden; background: var(--phone-bg); }
    .thumb-phone:has(img[data-preview-theme="dark"]) { --chrome-bg: #211f26; --chrome-fg: #e6e0e9; --chrome-muted: #cac4d0; --chrome-indicator: #4a4458; }
    .screen-thumb img { display: block; width: 100%; flex: 1; min-height: 0; height: auto; object-fit: cover; object-position: top; background: var(--phone-bg); }
    .thumb-bar { display: flex; align-items: center; gap: 3px; flex: none; height: 13px; padding: 0 4px; background: var(--chrome-bg); color: var(--chrome-fg); }
    .thumb-bar-title { flex: 1; height: 3px; border-radius: 2px; background: currentColor; opacity: .35; margin-right: 6px; max-width: 34px; }
    .thumb-bar svg, .thumb-tab svg { width: 7px; height: 7px; fill: currentColor; flex: none; }
    .thumb-tabs { display: flex; justify-content: space-around; align-items: center; flex: none; height: 16px; background: var(--chrome-bg); color: var(--chrome-muted); }
    .thumb-tab { display: inline-flex; align-items: center; justify-content: center; width: 14px; height: 8px; border-radius: 4px; }
    .thumb-tab.selected { color: var(--chrome-fg); background: var(--chrome-indicator); }
    .screen-info { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6px; padding-right: 28px; }
    .screen-title { font-size: 16px; font-weight: 600; color: var(--fg); text-decoration: none; overflow-wrap: anywhere; }
    .screen-title::after { content: ""; position: absolute; inset: 0; border-radius: 14px; } /* the whole card is the link */
    .screen-id { color: var(--muted); font-size: 13px; overflow-wrap: anywhere; }
    .screen-badges { display: flex; flex-wrap: wrap; gap: 6px; }
    .screen-meta { margin: auto 0 0; color: var(--muted); font-size: 12px; line-height: 1.5; }
    .screen-meta time { font-family: inherit; }
    details.menu.screen-menu { position: absolute; top: 10px; right: 10px; z-index: 1; }
    /* Components: the component alone, landscape, no phone frame. */
    td.thumb-wide { width: 220px; }
    td.thumb-wide img { width: 180px; aspect-ratio: auto; border: 1px solid var(--line); border-radius: 6px; background: var(--bg); }
    .visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .phone img { display: block; width: 100%; height: auto; box-sizing: border-box; border: 10px solid #1d1d1f; border-radius: 32px; background: var(--phone-bg); }
    .preview-controls { display: flex; align-items: center; justify-content: flex-start; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
    .preview-controls .preview-theme { margin-bottom: 0; }
    .phone-stage { position: relative; border: 10px solid #1d1d1f; border-radius: 32px; max-height: min(624px, calc(100vh - 150px)); overflow-y: auto; overflow-x: hidden; background: var(--phone-bg); scrollbar-width: none; -ms-overflow-style: none; }
    .phone-stage::-webkit-scrollbar { display: none; }
    .phone-stage.dragging, .phone-stage.dragging .phone-overlay { cursor: grabbing; user-select: none; }
    .phone-stage.phone-interactive-stage { max-height: none; overflow: hidden; }
    .phone-interactive-host { width: 100%; background: var(--phone-bg); }
    .phone-interactive-host iframe { display: block; border: 0; width: 100%; }
    .phone-interactive-status { margin-top: 6px; font-size: 12px; min-height: 16px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .phone-canvas { position: relative; width: 100%; }
    /* T-087: the app's native chrome around the rendered screen, pinned while the screen scrolls. */
    .phone-stage { --chrome-bg: #f3f0f7; --chrome-fg: #1d1b20; --chrome-muted: #49454f; --chrome-indicator: #e2dcf0; }
    .phone-stage:has(img[data-preview-theme="dark"]), .phone-stage[data-chrome-theme="dark"] { --chrome-bg: #211f26; --chrome-fg: #e6e0e9; --chrome-muted: #cac4d0; --chrome-indicator: #4a4458; }
    .phone-topbar { position: sticky; top: 0; z-index: 3; display: flex; align-items: center; gap: 4px; height: 44px; padding: 0 6px 0 10px;
      background: var(--chrome-bg); color: var(--chrome-fg); box-shadow: 0 1px 0 rgba(0, 0, 0, .06); }
    .phone-topbar[hidden], .phone-tabs[hidden] { display: none; }
    .phone-topbar-title { flex: 1; min-width: 0; padding-left: 4px; font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .phone-chrome-icon { display: inline-flex; align-items: center; justify-content: center; min-width: 32px; height: 32px; font-size: 11px; }
    .phone-chrome-icon svg { width: 20px; height: 20px; fill: currentColor; }
    .phone-tabs { position: sticky; bottom: 0; z-index: 3; display: flex; justify-content: space-around; padding: 6px 4px 8px;
      background: var(--chrome-bg); color: var(--chrome-muted); box-shadow: 0 -1px 0 rgba(0, 0, 0, .06); }
    .phone-tab { display: flex; flex-direction: column; align-items: center; gap: 2px; min-width: 0; flex: 1; font-size: 11px; }
    .phone-tab-icon { display: inline-flex; align-items: center; justify-content: center; width: 44px; height: 24px; border-radius: 12px; }
    .phone-tab-icon svg { width: 18px; height: 18px; fill: currentColor; }
    .phone-tab.selected { color: var(--chrome-fg); font-weight: 600; }
    .phone-tab.selected .phone-tab-icon { background: var(--chrome-indicator); }
    .phone-tab-label { max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .phone .phone-stage img { border: 0; border-radius: 0; }
    .phone img[data-preview-theme="dark"], .phone-stage:has(img[data-preview-theme="dark"]) { --phone-bg: #141218; }
    .phone img[data-preview-theme="light"], .phone-stage:has(img[data-preview-theme="light"]) { --phone-bg: #fff; }
    .phone img.preview-switching { opacity: 0; }
    .phone-overlay { position: absolute; inset: 0; cursor: pointer; }
    .phone-selected { position: absolute; pointer-events: none; border: 2px solid #FF2D9B; background: rgba(255, 45, 155, 0.10); border-radius: 4px; box-sizing: border-box; }
    .phone-hover { position: absolute; pointer-events: none; border: 2px solid var(--accent); background: rgba(56, 178, 172, 0.14); border-radius: 4px; box-sizing: border-box; }
    .phone-tip { position: absolute; pointer-events: none; padding: 2px 7px; border-radius: 4px; background: #1d1d1f; color: #fff; font: 11px/1.35 ui-monospace, SFMono-Regular, Menlo, monospace; white-space: nowrap; max-width: 92%; overflow: hidden; text-overflow: ellipsis; z-index: 2; box-shadow: 0 2px 6px rgba(0, 0, 0, .28); }
    @media (max-width: 1100px) { .split.with-phone { grid-template-columns: minmax(340px, 1fr) minmax(0, 2fr); } .split.with-phone .phone { grid-column: 1 / -1; position: static; max-width: 320px; } }
    @media (max-width: 760px) { .split.with-phone { grid-template-columns: 1fr; } }
    .tree a, .tree-list { display: block; padding: 4px 8px; border-radius: 4px; text-decoration: none; color: inherit;
                          white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .tree a.selected { background: var(--bg); outline: 2px solid var(--accent); }
    .tree a.dragging { opacity: .45; }
    .tree a.drop-before { box-shadow: inset 0 2px 0 var(--accent); }
    .tree a.drop-after { box-shadow: inset 0 -2px 0 var(--accent); }
    .tree a.drop-inside { background: var(--bg); outline: 2px dashed var(--accent); }
    .tree-list { font-size: 13px; text-transform: uppercase; letter-spacing: .04em; }
    /* Visual editor left column: the tree card, then custom components + the error list (owner 2026-12-06). */
    .tree-column { display: flex; flex-direction: column; gap: 16px; min-width: 0; }
    .screen-extras h2 { margin: 0 0 8px; font-size: 15px; }
    .screen-extras h2 + * { margin-top: 0; }
    .screen-extras .custom-uses + h2, .screen-extras p + h2 { margin-top: 20px; }
    .custom-uses { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 4px; }
    .custom-uses li { display: flex; align-items: center; gap: 6px; }
    .custom-uses li > a:first-child { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .tree .custom-uses a.edit-component { display: inline; padding: 2px 6px; font-size: 13px; color: var(--accent); }
    .tree-tools { display: flex; align-items: center; gap: 4px; }
    .tree-tools > a { flex: 1 0 auto; }
    button.tree-all { white-space: nowrap; margin: 0; padding: 2px 6px; font-size: 12px; color: var(--muted); background: none; border: 0; cursor: pointer; }
    button.tree-all:hover { color: var(--accent); }
    .tree-row { display: flex; align-items: center; }
    .tree-row[hidden] { display: none; }
    .tree-row > a { flex: 1; min-width: 0; }
    button.tree-toggle, .tree-toggle-spacer { flex: 0 0 18px; width: 18px; height: 22px; margin: 0; padding: 0; }
    button.tree-toggle { font-size: 15px; line-height: 22px; color: var(--muted); background: none; border: 0; border-radius: 4px; cursor: pointer; }
    button.tree-toggle:hover { color: var(--accent); background: var(--bg); }
    .tree-row.collapsed > a::after { content: " …"; color: var(--muted); }
    details.group { border: 1px solid var(--line); border-radius: 6px; margin: 12px 0; padding: 8px 12px; }
    details.group > summary { cursor: pointer; font-weight: 600; }
    details.group.sub-group { border-style: dashed; background: var(--bg); margin: 8px 0 4px; padding: 6px 10px; }
    details.group.sub-group > summary { font-weight: 500; font-size: 13px; color: var(--muted); }
    details.group .fields { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 12px; margin-top: 8px; align-items: start; }
    .field-row { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 12px; align-items: start; }
    @media (max-width: 1100px) {
      details.group .fields, .field-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    }
    details.group .fields.grid-2 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    details.group .fields > .field, .field-row > .field { min-width: 0; }
    details.group .fields > .field > label:not(.toggle),
    .field-row > .field > label:not(.toggle) { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    details.group .fields .field select, details.group .fields .field input:not([type="checkbox"]),
    .field-row .field select, .field-row .field input:not([type="checkbox"]) { width: 100%; box-sizing: border-box; }
    details.group .fields > details, details.group .fields > .field:has(textarea), details.group .fields > .variant-type { grid-column: 1 / -1; }
    .required { color: var(--error); }
    .panel { min-width: 0; }
    .panel > .card { margin-bottom: 16px; }
    .toolbar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; margin-bottom: 8px; }
    .toolbar button { margin: 0; padding: 6px 12px; }
    .toolbar button:disabled { opacity: .4; cursor: default; }
    .undo-btn { display: inline-flex; align-items: center; gap: 5px; }
    .undo-btn svg { width: 15px; height: 15px; stroke: currentColor; fill: none; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
    button.danger { background: var(--error); }
    label.inline { display: inline-flex; gap: 8px; align-items: center; margin: 0; }
    .chips { display: flex; flex-wrap: wrap; gap: 6px; }
    button.chip { margin: 0; padding: 4px 8px; background: var(--bg); color: var(--fg); border: 1px solid var(--line);
                  max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; text-align: left; }
    button.chip[aria-selected="true"] { background: var(--accent); color: var(--on-accent); border-color: var(--accent); }
    .fields-title { font: 600 12px var(--mono); text-transform: uppercase; letter-spacing: .06em; margin: 12px 0 6px; }
    fieldset.plain { border: 0; margin: 0; padding: 0; }
    details.menu { position: relative; display: inline-block; }
    details.menu > summary { list-style: none; cursor: pointer; padding: 2px 10px; border-radius: 4px;
                             border: 1px solid var(--line); background: var(--bg); color: var(--fg); font-weight: 600; }
    details.menu > summary::-webkit-details-marker { display: none; }
    details.menu[open] > .menu-list { position: absolute; right: 0; top: calc(100% + 4px); z-index: 10; min-width: 150px;
                                       background: var(--card); border: 1px solid var(--line-strong); border-radius: 6px;
                                       padding: 4px; }
    details.menu .menu-list button { display: block; width: 100%; margin: 0; padding: 6px 10px; text-align: left;
                                     background: transparent; color: var(--fg); border-radius: 4px; }
    details.menu .menu-list button:hover { background: var(--bg); }
    details.menu .menu-list button.danger { color: var(--error); }
    .field { margin-bottom: 8px; }
    .help { font-size: 13px; }
    select { padding: 8px; font: inherit; color: inherit; background: var(--bg); border: 1px solid var(--line-strong); border-radius: 4px; }
    textarea.json { min-height: 0; }
    label.toggle { font-weight: normal; }
    label.toggle input { width: auto; }
    .card-head { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 8px; }
    .card-head h2 { margin: 0; }
    .card-title { display: flex; align-items: baseline; flex-wrap: wrap; gap: 4px 12px; min-width: 0; }
    .component-link { font-size: 14px; white-space: nowrap; }
    .btn-link { display: inline-block; padding: 6px 14px; font-size: 14px; font-weight: 600; color: var(--on-accent);
                background: var(--accent); border-radius: 4px; text-decoration: none; white-space: nowrap; }
    .btn-link:hover { opacity: .9; }
    .item-list { display: flex; flex-direction: column; gap: 8px; margin-top: 12px; }
    .item-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 10px 14px;
                border: 1px solid var(--line); border-radius: 6px; background: var(--bg); text-decoration: none;
                color: inherit; transition: border-color .15s ease; }
    .item-row:hover { border-color: var(--accent); }
    .item-main { display: flex; align-items: center; gap: 10px; min-width: 0; }
    .item-name { font-weight: 600; color: var(--fg); flex-shrink: 0; }
    .item-meta { font-size: 13px; color: var(--muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .item-badge { display: inline-block; padding: 3px 8px; border-radius: 3px; font: 600 10px/1 var(--mono); letter-spacing: .09em; text-transform: uppercase;
                  background: var(--card); border: 1px solid var(--line); color: var(--accent); white-space: nowrap; }
    .item-chevron { color: var(--muted); font-size: 18px; line-height: 1; flex-shrink: 0; }
    .create-bar { display: flex; flex-wrap: wrap; gap: 8px; margin: 0 0 16px; }
    .bar-link { display: inline-flex; align-items: center; gap: 6px; padding: 6px 12px; font: 600 12px var(--mono);
                letter-spacing: .04em; color: var(--accent); background: var(--card); border: 1px solid var(--line-strong);
                border-radius: 4px; text-decoration: none; white-space: nowrap; }
    .bar-link:hover { border-color: var(--accent); background: var(--accent-bg); }
    header .brand { display: inline-flex; align-items: center; gap: 10px; font: 600 14px var(--mono); letter-spacing: .02em; }
    header .brand .cc-logo { display: block; flex: 0 0 auto; }
    .debug-badge { display: inline-block; margin-left: 8px; padding: 2px 7px; border-radius: 3px; font: 600 10px/1.4 var(--mono);
                   font-weight: 600; text-transform: uppercase; letter-spacing: .04em; color: var(--accent);
                   background: color-mix(in srgb, var(--accent) 12%, transparent); vertical-align: middle; }
    button.ui-id-btn { display: inline-flex; align-items: center; justify-content: center; width: 22px; height: 22px;
                       padding: 0; margin: 0 0 0 6px; vertical-align: middle; background: transparent;
                       color: var(--muted); border: 1px solid transparent; border-radius: 4px; opacity: .55;
                       cursor: pointer; transition: opacity .12s ease, color .12s ease, border-color .12s ease; }
    button.ui-id-btn:hover { opacity: 1; color: var(--accent); border-color: var(--line); background: var(--bg); }
    button.ui-id-btn svg { width: 13px; height: 13px; fill: none; stroke: currentColor; stroke-width: 1.8;
                           stroke-linecap: round; stroke-linejoin: round; }
    button.ui-id-btn .icon-ok { display: none; }
    button.ui-id-btn.copied { opacity: 1; color: #2b8a3e; border-color: #2b8a3e; background: var(--bg); }
    button.ui-id-btn.copied .icon-link { display: none; }
    button.ui-id-btn.copied .icon-ok { display: block; }
    .header-actions { display: flex; align-items: center; gap: 10px; }
    button.theme-toggle { margin: 0; padding: 5px 10px; background: var(--bg); color: var(--fg);
                          border: 1px solid var(--line-strong); border-radius: 4px; font-size: 14px; line-height: 1.2; }
    button.theme-toggle:hover { border-color: var(--accent); }
    button.theme-toggle svg, .preview-theme button.chip svg { display: block; }
    .preview-theme { display: inline-flex; gap: 4px; margin-bottom: 8px; }
    .preview-theme button.chip, .preview-controls button.chip { font-size: 13px; padding: 3px 9px; margin: 0; }
    .preview-theme button.chip.preview-theme-toggle { font-size: 15px; padding: 3px 10px; line-height: 1.2; }
    .preview-theme button.chip[aria-pressed="true"]:not(.preview-theme-toggle),
    .preview-controls button.chip[aria-pressed="true"]:not(.preview-theme-toggle) { background: var(--accent); color: var(--on-accent); border-color: var(--accent); }
    .ai-messages { max-height: 360px; overflow-y: auto; display: flex; flex-direction: column; gap: 10px;
                   padding: 12px; margin-bottom: 12px; border: 0; border-radius: 6px; background: var(--card); }
    .ai-msg { padding: 10px 12px; border-radius: 6px; max-width: 92%; white-space: pre-wrap; overflow-wrap: anywhere; font-size: 14px; }
    .ai-msg-user { align-self: flex-end; background: color-mix(in srgb, var(--accent) 14%, var(--card)); border: 1px solid color-mix(in srgb, var(--accent) 35%, var(--line)); }
    .ai-msg-assistant { align-self: flex-start; background: var(--card); border: 1px solid var(--line); }
    .ai-msg-img { display: block; max-width: 180px; max-height: 140px; border-radius: 4px; margin-bottom: 6px; border: 1px solid var(--line); }
    .ai-image-preview { display: inline-flex; align-items: center; gap: 8px; margin-bottom: 8px; padding: 6px 8px;
                        border: 1px solid var(--line); border-radius: 6px; background: var(--bg); }
    .ai-image-preview[hidden] { display: none; }
    .ai-image-preview img { max-height: 56px; max-width: 96px; border-radius: 4px; }
    .ai-prompt { min-height: 76px; font-family: inherit; }
    .cc-color { display: flex; gap: 6px; align-items: center; }
    .cc-color input[type=text], .cc-color input:not([type]) { flex: 1; min-width: 0; }
    details.cc-picker { position: relative; flex: 0 0 auto; }
    details.cc-picker > summary { list-style: none; cursor: pointer; width: 36px; height: 34px; padding: 3px;
      display: flex; align-items: center; justify-content: center; border: 1px solid var(--line-strong); border-radius: 4px;
      background: var(--bg); user-select: none; box-sizing: border-box; }
    details.cc-picker > summary::-webkit-details-marker { display: none; }
    details.cc-picker > summary:hover { border-color: var(--accent); }
    details.cc-picker[data-disabled="true"] > summary { pointer-events: none; opacity: .5; cursor: default; }
    .cc-chip { width: 100%; height: 100%; border-radius: 4px; border: 1px solid rgba(128,128,128,.35);
      background-image: linear-gradient(45deg, rgba(128,128,128,.22) 25%, transparent 25%),
        linear-gradient(-45deg, rgba(128,128,128,.22) 25%, transparent 25%),
        linear-gradient(45deg, transparent 75%, rgba(128,128,128,.22) 75%),
        linear-gradient(-45deg, transparent 75%, rgba(128,128,128,.22) 75%);
      background-size: 8px 8px; background-position: 0 0, 0 4px, 4px -4px, -4px 0; position: relative; overflow: hidden; }
    .cc-chip-fill { position: absolute; inset: 0; }
    details.cc-picker[open] > .cc-picker-pop { position: absolute; left: 0; top: calc(100% + 4px); z-index: 60;
      width: 232px; padding: 10px; background: var(--card); border: 1px solid var(--line-strong); border-radius: 6px;
      box-sizing: border-box; }
    details.cc-picker.cc-pop-right[open] > .cc-picker-pop { left: auto; right: 0; }
    .cc-sv { position: relative; width: 100%; height: 132px; border-radius: 4px; cursor: crosshair; touch-action: none;
      border: 1px solid rgba(128,128,128,.3); overflow: hidden; user-select: none; }
    .cc-sv::before { content: ""; position: absolute; inset: 0; background: linear-gradient(to right, #fff, rgba(255,255,255,0)); }
    .cc-sv::after { content: ""; position: absolute; inset: 0; background: linear-gradient(to top, #000, rgba(0,0,0,0)); }
    .cc-sv-thumb { position: absolute; z-index: 2; width: 14px; height: 14px; border-radius: 50%;
      border: 2px solid #fff; box-shadow: 0 0 0 1px rgba(0,0,0,.55), 0 1px 3px rgba(0,0,0,.4);
      transform: translate(-50%, -50%); pointer-events: none; }
    .cc-hue { position: relative; width: 100%; height: 14px; margin: 10px 0 10px; border-radius: 999px; cursor: ew-resize;
      touch-action: none; border: 1px solid rgba(128,128,128,.3); user-select: none;
      background: linear-gradient(to right, #f00 0%, #ff0 17%, #0f0 33%, #0ff 50%, #00f 67%, #f0f 83%, #f00 100%); }
    .cc-hue-thumb { position: absolute; top: 50%; width: 14px; height: 14px; border-radius: 50%;
      border: 2px solid #fff; box-shadow: 0 0 0 1px rgba(0,0,0,.55), 0 1px 3px rgba(0,0,0,.4);
      transform: translate(-50%, -50%); pointer-events: none; }
    .cc-swatch-title { font-size: 11px; font-weight: 600; color: var(--muted); text-transform: uppercase;
      letter-spacing: .04em; margin: 0 0 6px; padding-top: 8px; border-top: 1px solid var(--line); }
    .cc-swatch-grid { display: grid; grid-template-columns: repeat(6, 1fr); gap: 6px; }
    button.cc-swatch { margin: 0; padding: 0; width: 28px; height: 24px; border-radius: 4px;
      border: 1px solid rgba(128,128,128,.35); cursor: pointer; }
    button.cc-swatch:hover { transform: scale(1.1); border-color: var(--fg); }
    /* Named values offered by the page (the designer's color params): a swatch and the name. */
    .cc-token-list { display: flex; flex-direction: column; gap: 4px; margin-bottom: 8px; }
    button.cc-token { display: flex; align-items: center; gap: 8px; margin: 0; padding: 3px 6px; width: 100%;
      background: var(--bg); color: var(--fg); border: 1px solid var(--line); border-radius: 4px; cursor: pointer;
      font: 12px ui-monospace, SFMono-Regular, Menlo, monospace; text-align: left; }
    button.cc-token:hover { border-color: var(--fg); }
    .cc-token-swatch { flex: 0 0 auto; width: 20px; height: 16px; border-radius: 4px; border: 1px solid rgba(128,128,128,.35);
      background-image: linear-gradient(45deg, #ccc 25%, transparent 25%, transparent 75%, #ccc 75%),
        linear-gradient(45deg, #ccc 25%, transparent 25%, transparent 75%, #ccc 75%);
      background-size: 8px 8px; background-position: 0 0, 4px 4px; }
    .cc-token-swatch > span { display: block; width: 100%; height: 100%; border-radius: 3px; }
    .crumb-sep { width: 1px; height: 20px; background: var(--line-strong); }
    .crumb-back { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border-radius: 4px; color: var(--fg); }
    .crumb-back:hover { background: var(--accent-bg); }
    .crumb-back svg { width: 18px; height: 18px; fill: none; stroke: currentColor; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
    .crumb-current { font: 600 14px var(--mono); }
  </style>
  <#if htmx><script src="/admin/assets/vendor/htmx-2.0.11/htmx.min.js" integrity="sha384-2OatzQy1H+Zd/IIrjr1TcuDGqLXeHhbooAyJY1KdQMKnr4LZ22k31GBLdYKHmVjg"></script></#if>
</head>
<body>
<#if user?has_content>
<header>
  <div style="display:flex;align-items:center;gap:12px">
    <a href="/admin/apps" style="text-decoration:none;color:inherit"><strong class="brand"><@logo/>compose-cast admin<#if debugMode!false><span class="debug-badge">debug</span></#if></strong></a>
    <#-- Where you are (owner 2026-12-20): Apps, a server page, or the app (back arrow = all apps). -->
    <#assign crumbLabels = {"apps": "Apps", "agents": "Agents", "server": "Server", "users": "Users"}>
    <#assign crumbSection = section!"">
    <#if app?? || crumbLabels[crumbSection]??>
    <span class="crumb-sep" aria-hidden="true"></span>
    <#if app?? || crumbSection != "apps">
      <a class="crumb-back" href="/admin/apps" title="All apps" aria-label="All apps"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 5l-7 7 7 7"/></svg></a>
    </#if>
    <#if !app??><span class="crumb-current" id="crumb-current">${crumbLabels[crumbSection]}</span></#if>
    </#if>
    <#if app??>
      <details class="app-switcher" style="position:relative">
        <summary style="cursor:pointer;list-style:none;padding:4px 10px;border:1px solid var(--line-strong);border-radius:4px;font:600 13px var(--mono);background:var(--bg)">${app.name} <span class="muted">(${app.slug})</span> ▾</summary>
        <div style="position:absolute;top:calc(100% + 4px);left:0;min-width:220px;z-index:50;background:var(--card);border:1px solid var(--line-strong);border-radius:6px;padding:6px;box-shadow:0 6px 20px rgba(0,0,0,.18)">
          <#list allApps![] as a>
            <a href="/admin/apps/${a.slug}/screens" style="display:flex;justify-content:space-between;align-items:center;padding:6px 8px;border-radius:4px;text-decoration:none;color:var(--fg);font:13px var(--mono)<#if a.slug == app.slug>;background:var(--accent-bg);font-weight:700</#if>">
              <span>${a.name}</span><span class="muted">${a.slug}</span>
            </a>
          </#list>
          <div style="border-top:1px solid var(--line);margin:6px 0"></div>
          <a href="/admin/apps" style="display:block;padding:6px 8px;border-radius:4px;text-decoration:none;font:600 12px var(--mono)">All apps →</a>
        </div>
      </details>
    </#if>
  </div>
  <div class="header-actions">
    <button type="button" id="theme-toggle" class="theme-toggle" aria-label="Toggle dark/light mode" title="Switch admin theme"></button>
    <form method="post" action="/admin/logout" style="margin: 0">
      <span class="muted">${user.email} (${role})</span>
      <button type="submit">Log out</button>
    </form>
  </div>
</header>
<div class="shell">
  <#assign current = section!"">
  <nav class="rail" aria-label="Main">
    <a href="/admin/apps"<#if current == "apps"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="7.5" height="7.5" rx="1.5"/><rect x="13.5" y="3" width="7.5" height="7.5" rx="1.5"/><rect x="3" y="13.5" width="7.5" height="7.5" rx="1.5"/><rect x="13.5" y="13.5" width="7.5" height="7.5" rx="1.5"/></svg>
      <span>Apps</span>
    </a>
    <#if app??>
    <a href="${appBase}/screens"<#if current == "screens"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="6" y="2.5" width="12" height="19" rx="2.5"/><path d="M10.5 18.5h3"/></svg>
      <span>Screens</span>
    </a>
    <#if hasComponents!false>
    <a href="${appBase}/components"<#if current == "components"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="8" height="8" rx="1.5"/><circle cx="17" cy="7" r="4"/><path d="M7 13.5 L11 20.5 H3 Z"/><rect x="13" y="13" width="8" height="8" rx="4" ry="1.5"/></svg>
      <span>Components</span>
    </a>
    </#if>
    <a href="${appBase}/navigation"<#if current == "navigation"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="18" height="18" rx="2.5"/><path d="M3 15.5h18"/><circle cx="8" cy="18.5" r="1"/><circle cx="12" cy="18.5" r="1"/><circle cx="16" cy="18.5" r="1"/></svg>
      <span>Navigation</span>
    </a>
    <a href="${appBase}/templates"<#if current == "templates"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="18" height="18" rx="2.5"/><path d="M3 9h18M9 9v12"/></svg>
      <span>Templates</span>
    </a>
    <a href="${appBase}/settings"<#if current == "settings"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3.2"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/></svg>
      <span>Settings</span>
    </a>
    <#else>
    <#-- Server-wide pages: only outside an app (the apps list, Agents, Server, Users). -->
    <a href="/admin/agents"<#if current == "agents"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="8" cy="12" r="4"/><path d="M12 12h9.5M18 12v3.5M21 12v2.5"/></svg>
      <span>Agents</span>
    </a>
    <a href="/admin/server"<#if current == "server"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="4" width="18" height="6" rx="1.5"/><rect x="3" y="14" width="18" height="6" rx="1.5"/><circle cx="7" cy="7" r=".8"/><circle cx="7" cy="17" r=".8"/></svg>
      <span>Server</span>
    </a>
    <#if isAdmin!false>
    <a href="/admin/users"<#if current == "users"> aria-current="page"</#if>>
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="9" cy="8" r="3.5"/><path d="M2.5 19.5c.8-3.2 3.3-5 6.5-5s5.7 1.8 6.5 5"/><circle cx="17" cy="9.5" r="2.5"/><path d="M17.5 14.5c2 .3 3.5 1.7 4 4"/></svg>
      <span>Users</span>
    </a>
    </#if>
    </#if>
  </nav>
  <div class="shell-main">
<#nested>
  </div>
</div>
<#else>
<#nested>
</#if>
<script>
  (function () {
    const THEME_MOON = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5Z"/></svg>';
    const THEME_SUN = '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M4.9 4.9l1.8 1.8M17.3 17.3l1.8 1.8M4.9 19.1l1.8-1.8M17.3 6.7l1.8-1.8"/></svg>';
    function currentAdminTheme() {
      return document.documentElement.dataset.theme === "dark" ? "dark" : "light";
    }
    function setPreviewImage(img, theme, bust) {
      if (!img) return;
      const base = (img.dataset.baseSrc || img.getAttribute("src") || "").split("?")[0];
      if (!base) return;
      const prevTheme = img.dataset.previewTheme;
      img.dataset.baseSrc = base;
      img.dataset.previewTheme = theme;
      // data-preview-query: extra parameters kept on every reload (the editor's `node=` selection frame).
      const extra = img.dataset.previewQuery ? "&" + img.dataset.previewQuery : "";
      const nextSrc = base + "?theme=" + theme + extra + (bust ? "&t=" + Date.now() : "");
      if (prevTheme !== theme && img.getAttribute("src") !== nextSrc) {
        img.classList.add("preview-switching");
        const reveal = function () { img.classList.remove("preview-switching"); };
        img.addEventListener("load", reveal, { once: true });
        img.addEventListener("error", reveal, { once: true });
      }
      img.src = nextSrc;
      if (img.complete && img.naturalWidth > 0) img.classList.remove("preview-switching");
    }
    window.composeCastPreviewTheme = function (img) {
      return (img && img.dataset.previewTheme) || currentAdminTheme();
    };
    function syncSwitchers(adminTheme) {
      document.querySelectorAll(".preview-theme[data-preview-target]").forEach(function (group) {
        if (group.dataset.manual === "true") return;
        applyGroupTheme(group, adminTheme, false);
      });
      document.querySelectorAll("img[data-theme-thumb]").forEach(function (img) {
        setPreviewImage(img, adminTheme, false);
      });
    }
    function applyGroupTheme(group, theme, bust) {
      const dark = theme === "dark";
      group.dataset.theme = dark ? "dark" : "light";
      const toggleBtn = group.querySelector("button[data-preview-toggle]");
      if (toggleBtn) {
        toggleBtn.innerHTML = dark ? THEME_SUN : THEME_MOON;
        toggleBtn.dataset.previewMode = dark ? "light" : "dark";
        toggleBtn.title = dark ? "Switch preview to light mode" : "Switch preview to dark mode";
        toggleBtn.setAttribute("aria-label", toggleBtn.title);
        toggleBtn.setAttribute("aria-pressed", String(dark));
      } else {
        group.querySelectorAll("button[data-preview-mode]").forEach(function (b) {
          b.setAttribute("aria-pressed", String(b.dataset.previewMode === theme));
        });
      }
      const img = document.querySelector(group.dataset.previewTarget);
      if (img) setPreviewImage(img, group.dataset.theme, bust);
      group.dispatchEvent(new CustomEvent("composecast:preview-theme", {
        bubbles: true,
        detail: { theme: group.dataset.theme }
      }));
    }
    const toggle = document.getElementById("theme-toggle");
    function updateToggleButton() {
      if (!toggle) return;
      const dark = currentAdminTheme() === "dark";
      toggle.innerHTML = dark ? THEME_SUN : THEME_MOON;
      toggle.title = dark ? "Switch admin to light mode" : "Switch admin to dark mode";
      toggle.setAttribute("aria-label", toggle.title);
    }
    updateToggleButton();
    syncSwitchers(currentAdminTheme());
    if (toggle) {
      toggle.addEventListener("click", function () {
        const next = currentAdminTheme() === "dark" ? "light" : "dark";
        document.documentElement.dataset.theme = next;
        try { localStorage.setItem("composecast.adminTheme", next); } catch (e) {}
        updateToggleButton();
        syncSwitchers(next);
      });
    }
    document.addEventListener("click", function (e) {
      const btn = e.target.closest(".preview-theme button[data-preview-mode]");
      if (!btn) return;
      const group = btn.closest(".preview-theme");
      const next = btn.hasAttribute("data-preview-toggle")
        ? (group.dataset.theme === "dark" ? "light" : "dark")
        : btn.dataset.previewMode;
      group.dataset.manual = "true";
      applyGroupTheme(group, next, true);
    });

    // Unified color picker (custom HSV + Material Design palette in one popover) across Settings, Visual editor & Designer.
    const MATERIAL_COLORS = [
      ["Red", "#F44336"], ["Pink", "#E91E63"], ["Purple", "#9C27B0"], ["Deep Purple", "#673AB7"], ["Indigo", "#3F51B5"], ["Blue", "#2196F3"],
      ["Light Blue", "#03A9F4"], ["Cyan", "#00BCD4"], ["Teal", "#009688"], ["Green", "#4CAF50"], ["Light Green", "#8BC34A"], ["Lime", "#CDDC39"],
      ["Yellow", "#FFEB3B"], ["Amber", "#FFC107"], ["Orange", "#FF9800"], ["Deep Orange", "#FF5722"], ["M3 Primary", "#6200EE"], ["M3 Dark Primary", "#D0BCFF"],
      ["White", "#FFFFFF"], ["M3 Surface", "#F3EDF7"], ["Grey 300", "#E0E0E0"], ["Grey 600", "#757575"], ["M3 Dark Surface", "#211F26"], ["M3 Dark Bg", "#141218"],
    ];
    function parseHex6(val) {
      const s = (val || "").trim();
      if (/^#[0-9a-fA-F]{6}$/.test(s)) return s.toUpperCase();
      if (/^#[0-9a-fA-F]{8}$/.test(s)) return "#" + s.slice(3).toUpperCase();
      return null;
    }
    function hexToHsv(hex, fallbackHue) {
      const clean = parseHex6(hex) || "#000000";
      const r = parseInt(clean.slice(1, 3), 16) / 255;
      const g = parseInt(clean.slice(3, 5), 16) / 255;
      const b = parseInt(clean.slice(5, 7), 16) / 255;
      const max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min;
      let h = fallbackHue || 0;
      if (d !== 0) {
        if (max === r) h = ((g - b) / d + (g < b ? 6 : 0)) * 60;
        else if (max === g) h = ((b - r) / d + 2) * 60;
        else h = ((r - g) / d + 4) * 60;
      }
      return { h: (h + 360) % 360, s: max === 0 ? 0 : d / max, v: max };
    }
    function hsvToHex(h, s, v) {
      const c = v * s;
      const x = c * (1 - Math.abs(((h / 60) % 2) - 1));
      const m = v - c;
      let r = 0, g = 0, b = 0;
      if (h < 60) { r = c; g = x; }
      else if (h < 120) { r = x; g = c; }
      else if (h < 180) { g = c; b = x; }
      else if (h < 240) { g = x; b = c; }
      else if (h < 300) { r = x; b = c; }
      else { r = c; b = x; }
      const toByte = function (n) { return Math.round((n + m) * 255).toString(16).padStart(2, "0"); };
      return ("#" + toByte(r) + toByte(g) + toByte(b)).toUpperCase();
    }
    window.composeCastColorPicker = function (opts) {
      const disabled = !!opts.disabled;
      const onInput = opts.onInput || function () {};
      const onChange = opts.onChange || function () {};
      let hsv = hexToHsv(opts.value, 220);

      const details = document.createElement("details");
      details.className = "cc-picker";
      if (disabled) details.dataset.disabled = "true";

      const summary = document.createElement("summary");
      summary.title = "Pick color (custom or Material Design)";
      summary.setAttribute("aria-label", "Pick color");
      const chip = document.createElement("span");
      chip.className = "cc-chip";
      const chipFill = document.createElement("span");
      chipFill.className = "cc-chip-fill";
      chip.appendChild(chipFill);
      summary.appendChild(chip);

      const pop = document.createElement("div");
      pop.className = "cc-picker-pop";

      const sv = document.createElement("div");
      sv.className = "cc-sv";
      const svThumb = document.createElement("div");
      svThumb.className = "cc-sv-thumb";
      sv.appendChild(svThumb);

      const hue = document.createElement("div");
      hue.className = "cc-hue";
      const hueThumb = document.createElement("div");
      hueThumb.className = "cc-hue-thumb";
      hue.appendChild(hueThumb);

      // Named values (e.g. "{{params.bg}}", "{{brand.primaryColor}}") listed above the palette, in groups:
      // opts.tokenGroups = [{title, tokens: () → [{label, value, color}]}] (or one group: opts.tokens +
      // opts.tokensTitle). Read each time the picker opens; a click hands the value to opts.onToken.
      const groups = opts.tokenGroups || (opts.tokens ? [{ title: opts.tokensTitle || "Values", tokens: opts.tokens }] : []);
      const tokenBox = document.createElement("div");
      tokenBox.className = "cc-token-groups";
      // #AARRGGBB (the RC/brand form) as CSS; #RRGGBB and the rest pass through.
      function cssOf(color) {
        const s = (color || "").trim();
        if (!/^#[0-9a-fA-F]{8}$/.test(s)) return s;
        return "rgba(" + [3, 5, 7].map(function (i) { return parseInt(s.slice(i, i + 2), 16); }).join(",") + "," +
          (parseInt(s.slice(1, 3), 16) / 255).toFixed(3) + ")";
      }
      function renderTokens() {
        tokenBox.innerHTML = "";
        groups.forEach(function (group) {
          const tokens = group.tokens ? group.tokens() : [];
          if (!tokens.length) return;
          const title = document.createElement("p");
          title.className = "cc-swatch-title";
          title.textContent = group.title;
          const list = document.createElement("div");
          list.className = "cc-token-list";
          list.dataset.group = group.title;
          tokens.forEach(function (tk) {
            const b = document.createElement("button");
            b.type = "button";
            b.className = "cc-token";
            b.dataset.token = tk.value;
            b.title = tk.value + (tk.color ? " (" + tk.color + ")" : "");
            const sw = document.createElement("span");
            sw.className = "cc-token-swatch";
            const fill = document.createElement("span");
            if (tk.color) fill.style.background = cssOf(tk.color);
            sw.appendChild(fill);
            const name = document.createElement("span");
            name.textContent = tk.label;
            b.append(sw, name);
            b.addEventListener("click", function () {
              if (disabled) return;
              const hex = parseHex6(tk.color);
              if (hex) hsv = hexToHsv(hex, hsv.h);
              renderControls(hex);
              if (opts.onToken) opts.onToken(tk.value);
              details.open = false;
            });
            list.appendChild(b);
          });
          tokenBox.append(title, list);
        });
      }

      const heading = document.createElement("p");
      heading.className = "cc-swatch-title";
      heading.textContent = "Material Design";
      const grid = document.createElement("div");
      grid.className = "cc-swatch-grid";

      function renderControls(explicitHex) {
        const hex = explicitHex === null ? null : (explicitHex || hsvToHex(hsv.h, hsv.s, hsv.v));
        chipFill.style.background = hex || "transparent";
        sv.style.backgroundColor = "hsl(" + Math.round(hsv.h) + ", 100%, 50%)";
        svThumb.style.left = (hsv.s * 100) + "%";
        svThumb.style.top = ((1 - hsv.v) * 100) + "%";
        svThumb.style.backgroundColor = hsvToHex(hsv.h, hsv.s, hsv.v);
        hueThumb.style.left = ((hsv.h / 360) * 100) + "%";
        hueThumb.style.backgroundColor = "hsl(" + Math.round(hsv.h) + ", 100%, 50%)";
      }

      function bindDrag(el, update) {
        el.addEventListener("pointerdown", function (ev) {
          if (disabled) return;
          ev.preventDefault();
          el.setPointerCapture(ev.pointerId);
          update(ev);
          onInput(hsvToHex(hsv.h, hsv.s, hsv.v));
          function move(e) {
            update(e);
            onInput(hsvToHex(hsv.h, hsv.s, hsv.v));
          }
          function up() {
            el.removeEventListener("pointermove", move);
            el.removeEventListener("pointerup", up);
            el.removeEventListener("pointercancel", up);
            onChange(hsvToHex(hsv.h, hsv.s, hsv.v));
          }
          el.addEventListener("pointermove", move);
          el.addEventListener("pointerup", up);
          el.addEventListener("pointercancel", up);
        });
      }

      bindDrag(sv, function (ev) {
        const r = sv.getBoundingClientRect();
        hsv.s = Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width));
        hsv.v = Math.max(0, Math.min(1, 1 - (ev.clientY - r.top) / r.height));
        renderControls();
      });

      bindDrag(hue, function (ev) {
        const r = hue.getBoundingClientRect();
        hsv.h = Math.max(0, Math.min(359.99, ((ev.clientX - r.left) / r.width) * 360));
        renderControls();
      });

      MATERIAL_COLORS.forEach(function (entry) {
        const b = document.createElement("button");
        b.type = "button";
        b.className = "cc-swatch";
        b.style.background = entry[1];
        b.title = entry[0] + " (" + entry[1] + ")";
        b.setAttribute("aria-label", entry[0] + " " + entry[1]);
        b.addEventListener("click", function () {
          if (disabled) return;
          hsv = hexToHsv(entry[1], hsv.h);
          renderControls(entry[1]);
          onInput(entry[1]);
          onChange(entry[1]);
          details.open = false;
        });
        grid.appendChild(b);
      });

      details.addEventListener("toggle", function () {
        if (!details.open) return;
        renderTokens();
        document.querySelectorAll("details.cc-picker[open]").forEach(function (other) {
          if (other !== details) other.open = false;
        });
        const rect = summary.getBoundingClientRect();
        details.classList.toggle("cc-pop-right", rect.left + 240 > window.innerWidth);
      });

      pop.append(sv, hue, tokenBox, heading, grid);
      renderTokens();
      details.append(summary, pop);
      renderControls(parseHex6(opts.value));

      return {
        el: details,
        setColor: function (val) {
          const parsed = parseHex6(val);
          if (parsed) {
            hsv = hexToHsv(parsed, hsv.h);
            renderControls(parsed);
          } else {
            renderControls(null);
          }
        },
      };
    };
    const BRAND_COLOR_FIELDS = [
      ["primaryColor", "Primary"],
      ["secondaryColor", "Secondary"],
      ["backgroundColor", "Background"],
      ["surfaceColor", "Surface"],
      ["textColor", "Text"],
      ["outlineColor", "Outline"],
    ];
    function readBrandPalette() {
      const el = document.getElementById("brand-colors");
      if (!el) return null;
      try { return JSON.parse(el.textContent || "null"); } catch (_) { return null; }
    }
    function brandPaletteForCurrentTheme(brand) {
      if (!brand) return null;
      const phoneImg = document.getElementById("screen-phone-img");
      const theme = window.composeCastPreviewTheme ? window.composeCastPreviewTheme(phoneImg) : currentAdminTheme();
      return theme === "dark" && brand.dark ? brand.dark : brand;
    }
    function resolveBrandColor(brand, value) {
      const m = /^\{\{brand\.([a-zA-Z]+)\}\}$/.exec((value || "").trim());
      if (!m || !brand) return value;
      const palette = brandPaletteForCurrentTheme(brand);
      return (palette && palette[m[1]]) || "";
    }
    function enhanceColorInputs(root) {
      const brand = readBrandPalette();
      const tokenGroups = brand ? [{
        title: "Brand",
        tokens: function () {
          const palette = brandPaletteForCurrentTheme(brand) || {};
          return BRAND_COLOR_FIELDS.map(function (entry) {
            return { label: entry[1], value: "{{brand." + entry[0] + "}}", color: palette[entry[0]] || null };
          });
        },
      }] : null;
      (root || document).querySelectorAll("input[data-color-picker='true']:not([data-color-ready])").forEach(function (input) {
        input.dataset.colorReady = "true";
        const disabled = input.disabled || input.readOnly;
        const wrap = document.createElement("div");
        wrap.className = "cc-color";
        input.parentNode.insertBefore(wrap, input);
        function applyHex(hex, commit) {
          const old = input.value.trim();
          const alpha = /^#[0-9a-fA-F]{8}$/.test(old) ? old.slice(1, 3) : "";
          input.value = "#" + alpha + hex.slice(1).toUpperCase();
          input.dispatchEvent(new Event("input", { bubbles: true }));
          if (commit) input.dispatchEvent(new Event("change", { bubbles: true }));
        }
        const picker = window.composeCastColorPicker({
          value: resolveBrandColor(brand, input.value),
          disabled: disabled,
          tokenGroups: tokenGroups || undefined,
          onToken: function (token) {
            input.value = token;
            picker.setColor(resolveBrandColor(brand, token));
            input.dispatchEvent(new Event("input", { bubbles: true }));
            input.dispatchEvent(new Event("change", { bubbles: true }));
          },
          onInput: function (hex) { applyHex(hex, false); },
          onChange: function (hex) { applyHex(hex, true); },
        });
        input.addEventListener("input", function () {
          picker.setColor(resolveBrandColor(brand, input.value));
        });
        wrap.append(picker.el, input);
      });
    }
    window.composeCastEnhanceColors = enhanceColorInputs;
    enhanceColorInputs(document);
    <#if htmx>document.addEventListener("htmx:afterSwap", function (e) { enhanceColorInputs(e.target); });</#if>
    document.addEventListener("click", function (e) {
      document.querySelectorAll("details.cc-picker[open]").forEach(function (d) {
        if (!d.contains(e.target)) d.open = false;
      });
    });
    document.addEventListener("keydown", function (e) {
      if (e.key === "Escape") {
        document.querySelectorAll("details.cc-picker[open]").forEach(function (d) { d.open = false; });
      }
    });
  })();
</script>
<#if debugMode!false>
<script>
  document.addEventListener("click", function (e) {
    const btn = e.target.closest("button.ui-id-btn[data-ui-id]");
    if (!btn) return;
    e.preventDefault();
    e.stopPropagation();
    const id = btn.dataset.uiId;
    const mark = () => {
      btn.classList.add("copied");
      clearTimeout(btn._t);
      btn._t = setTimeout(() => btn.classList.remove("copied"), 1200);
    };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(id).then(mark).catch(() => fallbackCopy(id, mark));
    } else {
      fallbackCopy(id, mark);
    }
    function fallbackCopy(text, done) {
      const ta = document.createElement("textarea");
      ta.value = text;
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      try { document.execCommand("copy"); done(); } finally { ta.remove(); }
    }
  });
</script>
</#if>
</body>
</html>
</#macro>
