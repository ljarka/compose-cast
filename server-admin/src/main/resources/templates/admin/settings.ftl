<#import "_layout.ftl" as layout>
<#macro color field label value="" optional=false>
  <div>
    <label for="${field}">${label}<#if optional> <span class="muted">(optional)</span></#if></label>
    <input id="${field}" name="${field}" value="${value}" data-color-picker="true" placeholder="<#if optional>built-in default<#else>#RRGGBB</#if>"<#if !isAdmin> readonly</#if>>
  </div>
</#macro>
<@layout.page title=title user=user role=role>
<main class="wide">
  <h1>Settings<@layout.uid "admin:settings.header"/></h1>
  <#if saved><p class="ok" role="status">Saved. Apps get the new brand from their next request.</p></#if>
  <#if problems?has_content>
    <div class="card"><p class="error" role="alert">Not saved:</p>
      <ul class="problems"><#list problems as p><li><code>${p}</code></li></#list></ul></div>
  </#if>
  <#if !isAdmin><p class="muted">Only admins can change settings.</p></#if>
  <form class="card" method="post" action="/admin/settings" enctype="multipart/form-data">
    <h2>App<@layout.uid "admin:settings.app"/></h2>
    <div class="row">
      <div><label for="name">App name</label><input id="name" name="name" required value="${brand.name}"<#if !isAdmin> readonly</#if>></div>
      <div><label for="applicationId">Application id</label><input id="applicationId" name="applicationId" value="${applicationId}" placeholder="com.example.app"<#if !isAdmin> readonly</#if>></div>
      <div><label for="serverUrl">Server URL</label><input id="serverUrl" name="serverUrl" value="${serverUrl}" placeholder="https://app.example.com"<#if !isAdmin> readonly</#if>></div>
    </div>
    <p class="muted">Used when the app is built (export, T-010). The name is also the brand name in <code>/brand</code>.</p>

    <h2>Brand colors<@layout.uid "admin:settings.brand"/></h2>
    <div class="row">
      <@color "primaryColor" "Primary" brand.primaryColor/>
      <@color "secondaryColor" "Secondary" brand.secondaryColor/>
      <@color "backgroundColor" "Background" brand.backgroundColor/>
    </div>
    <div class="row">
      <@color "surfaceColor" "Surface (cards)" brand.surfaceColor true/>
      <@color "textColor" "Text" brand.textColor true/>
      <@color "outlineColor" "Outline (dividers)" brand.outlineColor true/>
    </div>
    <p class="muted">Colors as <code>#RRGGBB</code> or <code>#AARRGGBB</code>. Saving re-renders every screen with them.</p>

    <h2>Brand colors (Dark mode)<@layout.uid "admin:settings.brandDark"/></h2>
    <div class="row">
      <@color "darkPrimaryColor" "Primary" brand.darkPrimaryColor!"" true/>
      <@color "darkSecondaryColor" "Secondary" brand.darkSecondaryColor!"" true/>
      <@color "darkBackgroundColor" "Background" brand.darkBackgroundColor!"" true/>
    </div>
    <div class="row">
      <@color "darkSurfaceColor" "Surface (cards)" brand.darkSurfaceColor!"" true/>
      <@color "darkTextColor" "Text" brand.darkTextColor!"" true/>
      <@color "darkOutlineColor" "Outline (dividers)" brand.darkOutlineColor!"" true/>
    </div>
    <p class="muted">Optional dark-mode overrides. Empty fields use built-in dark defaults automatically when the phone is in dark mode.</p>

    <h2>AI Assistant<@layout.uid "admin:settings.ai"/></h2>
    <div class="row">
      <div style="flex: 0 1 200px">
        <label for="aiProvider">Provider</label>
        <select id="aiProvider" name="aiProvider" style="width: 100%"<#if !isAdmin> disabled</#if>>
          <option value=""<#if aiProvider == ""> selected</#if>>Disabled</option>
          <option value="ollama"<#if aiProvider == "ollama"> selected</#if>>Ollama</option>
          <option value="openai"<#if aiProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiBaseUrl">API Base URL</label>
        <input id="aiBaseUrl" name="aiBaseUrl" value="${aiBaseUrl}" placeholder="http://host.docker.internal:11434 or https://api.openai.com/v1"<#if !isAdmin> readonly</#if>>
      </div>
      <div>
        <label for="aiModel">Model</label>
        <input id="aiModel" name="aiModel" value="${aiModel}" placeholder="gemma3, llama3.2-vision, gpt-4o"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <div class="row">
      <div>
        <label for="aiApiKey">API key <span class="muted">(optional for Ollama)</span></label>
        <input id="aiApiKey" name="aiApiKey" type="password" value="" autocomplete="new-password" placeholder="<#if hasAiApiKey>•••••••• (saved — leave empty to keep)<#else>sk-… (leave empty if not needed)</#if>"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <#if isAdmin && hasAiApiKey><label class="toggle"><input type="checkbox" name="clearAiApiKey"> Clear saved API key</label></#if>
    <p class="muted">Enables the AI chat on custom component and screen pages (with optional inspiration image for vision-capable models). When running in Docker, use <code>http://host.docker.internal:11434</code> to reach Ollama on the host.</p>

    <h2>AI Image Generation<@layout.uid "admin:settings.ai-image"/></h2>
    <div class="row">
      <div style="flex: 0 1 200px">
        <label for="aiImageProvider">Provider</label>
        <select id="aiImageProvider" name="aiImageProvider" style="width: 100%"<#if !isAdmin> disabled</#if>>
          <option value=""<#if aiImageProvider == ""> selected</#if>>Disabled</option>
          <option value="openai"<#if aiImageProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiImageBaseUrl">API Base URL</label>
        <input id="aiImageBaseUrl" name="aiImageBaseUrl" value="${aiImageBaseUrl}" placeholder="https://openrouter.ai/api/v1 or https://api.openai.com/v1"<#if !isAdmin> readonly</#if>>
      </div>
      <div>
        <label for="aiImageModel">Image model</label>
        <input id="aiImageModel" name="aiImageModel" value="${aiImageModel}" placeholder="google/gemini-2.5-flash-image-preview, gpt-image-1"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <div class="row">
      <div>
        <label for="aiImageApiKey">API key</label>
        <input id="aiImageApiKey" name="aiImageApiKey" type="password" value="" autocomplete="new-password" placeholder="<#if hasAiImageApiKey>•••••••• (saved — leave empty to keep)<#else>sk-… (leave empty if not needed)</#if>"<#if !isAdmin> readonly</#if>>
      </div>
    </div>
    <#if isAdmin && hasAiImageApiKey><label class="toggle"><input type="checkbox" name="clearAiImageApiKey"> Clear saved image API key</label></#if>
    <p class="muted">Enables AI image generation on Image/Icon components in the visual editor and lets the Screen AI assistant generate bespoke images stored on this server.</p>

    <h2>Developer<@layout.uid "admin:settings.developer"/></h2>
    <label class="toggle"><input type="checkbox" name="debugMode"<#if debugMode!false> checked</#if><#if !isAdmin> disabled</#if>> Debug mode (show AI reference IDs on headings)</label>
    <p class="muted">Adds a copy button next to each heading and section so you can reference exact parts of the admin panel in AI prompts.</p>
    <#if isAdmin>
      <button type="submit">Save settings</button>
    </#if>
  </form>
  <#if hasLessons>
  <section class="card" id="lessons">
    <h2>AI lessons<@layout.uid "admin:settings.lessons"/></h2>
    <p class="muted">Rules the screen AI wrote after fixing its own mistakes. Approved lessons (at most ${maxLessons}) go into every screen prompt; approving one more replaces the least used. “Used” counts turns that concerned the lesson's component, “repeated” the ones where the error came back anyway.</p>
    <#if lessons?has_content>
    <table>
      <thead><tr><th>Lesson</th><th>Status</th><th>Effect</th><#if canEdit><th>Actions</th></#if></tr></thead>
      <tbody>
      <#list lessons as l>
        <tr data-lesson="${l.signature}">
          <td>
            ${l.text}
            <div class="muted"><code>${l.signature}</code> · from <code>${l.screenId}</code> · seen ${l.occurrences}×</div>
            <#if l.protocolSuggestion?has_content><div class="muted">Suggested protocol change: ${l.protocolSuggestion}</div></#if>
            <details><summary class="muted">Original error</summary><code>${l.problem}</code></details>
          </td>
          <td><span class="status">${l.approved?then("approved", "waiting for approval")}</span></td>
          <td class="muted"><#if l.approved>used ${l.uses}× · helped ${l.helped} · repeated ${l.repeats}<#if l.lastUsedAt?has_content><br>last ${l.lastUsedAt}</#if><#else>–</#if></td>
          <#if canEdit>
          <td>
            <div class="toolbar" style="margin: 0">
              <#if !l.approved><form method="post" action="/admin/settings/lessons/${l.id?c}/approve" style="margin: 0"><button type="submit">Approve</button></form></#if>
              <form method="post" action="/admin/settings/lessons/${l.id?c}/delete" style="margin: 0"><button type="submit" class="chip">Delete</button></form>
            </div>
          </td>
          </#if>
        </tr>
      </#list>
      </tbody>
    </table>
    <#else>
    <p class="muted">No lessons yet. When the AI fixes a refused screen in the phone chat, it proposes one there.</p>
    </#if>
  </section>
  </#if>
</main>
</@layout.page>
