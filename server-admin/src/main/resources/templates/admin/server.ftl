<#import "_layout.ftl" as layout>
<@layout.page title="Server settings" user=user role=role>
<main class="wide">
  <div class="editor-head">
    <h1>Server settings <@layout.uid "admin:server.header"/></h1>
    <#if notice?has_content><span class="ok header-notice">${notice}</span></#if>
  </div>
  <p class="muted" style="margin-top:0">Shared across every app on this server, like the agent tokens on the <a href="/admin/agents">Agents</a> page.</p>

  <form class="card" id="ai" method="post" action="/admin/server/ai">
    <h2 style="margin-top: 0">AI Assistant <@layout.uid "admin:server.ai"/></h2>
    <p class="muted" style="margin-top: 0">Used by the visual editor's screen AI, the component designer and the Preview app's authoring chat.
      <#if !(isAdmin!false)> Only server admins can change the AI providers.</#if></p>
    <#if aiProblems?size != 0>
      <ul class="problems error"><#list aiProblems as p><li>${p}</li></#list></ul>
    </#if>
    <div class="row">
      <div>
        <label for="aiProvider">Provider</label>
        <select id="aiProvider" name="aiProvider"<#if !(isAdmin!false)> disabled</#if> style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
          <option value=""<#if aiProvider == ""> selected</#if>>Off</option>
          <option value="ollama"<#if aiProvider == "ollama"> selected</#if>>Ollama</option>
          <option value="openai"<#if aiProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiBaseUrl">Base URL</label>
        <input id="aiBaseUrl" name="aiBaseUrl" value="${aiBaseUrl}" placeholder="http://localhost:11434"<#if !(isAdmin!false)> readonly</#if>>
      </div>
      <div>
        <label for="aiModel">Model</label>
        <input id="aiModel" name="aiModel" value="${aiModel}" placeholder="gpt-4o"<#if !(isAdmin!false)> readonly</#if>>
      </div>
    </div>
    <#if isAdmin!false>
      <div class="row">
        <div>
          <label for="aiApiKey">API key<#if hasAiApiKey> (saved — leave blank to keep)</#if></label>
          <input id="aiApiKey" name="aiApiKey" type="password" autocomplete="off">
        </div>
        <#if hasAiApiKey>
          <div style="flex:0 0 auto"><label class="toggle"><input type="checkbox" name="clearAiApiKey" value="on" style="width:auto"> Clear key</label></div>
        </#if>
      </div>
    </#if>

    <h2 style="margin-top: 24px">AI Image Generation <@layout.uid "admin:server.ai-image"/></h2>
    <div class="row">
      <div>
        <label for="aiImageProvider">Provider</label>
        <select id="aiImageProvider" name="aiImageProvider"<#if !(isAdmin!false)> disabled</#if> style="width:100%;padding:8px 10px;font:14px var(--mono);background:var(--bg);color:inherit;border:1px solid var(--line-strong);border-radius:4px">
          <option value=""<#if aiImageProvider == ""> selected</#if>>Off</option>
          <option value="openai"<#if aiImageProvider == "openai"> selected</#if>>OpenAI-compatible</option>
        </select>
      </div>
      <div>
        <label for="aiImageBaseUrl">Base URL</label>
        <input id="aiImageBaseUrl" name="aiImageBaseUrl" value="${aiImageBaseUrl}" placeholder="https://api.openai.com/v1"<#if !(isAdmin!false)> readonly</#if>>
      </div>
      <div>
        <label for="aiImageModel">Model</label>
        <input id="aiImageModel" name="aiImageModel" value="${aiImageModel}" placeholder="gpt-image-1"<#if !(isAdmin!false)> readonly</#if>>
      </div>
    </div>
    <#if isAdmin!false>
      <div class="row">
        <div>
          <label for="aiImageApiKey">API key<#if hasAiImageApiKey> (saved — leave blank to keep)</#if></label>
          <input id="aiImageApiKey" name="aiImageApiKey" type="password" autocomplete="off">
        </div>
        <#if hasAiImageApiKey>
          <div style="flex:0 0 auto"><label class="toggle"><input type="checkbox" name="clearAiImageApiKey" value="on" style="width:auto"> Clear key</label></div>
        </#if>
      </div>
      <button type="submit">Save AI settings</button>
    </#if>
  </form>

  <#if hasLessons!false>
  <section class="card" id="lessons" style="margin-top: 24px">
    <h2 style="margin-top: 0">AI lessons <@layout.uid "admin:server.lessons"/></h2>
    <p class="muted" style="margin-top: 0">Rules the screen AI learnt from its own fixed mistakes, shared across every app (up to ${maxLessons} approved).</p>
    <#if lessons?size == 0>
      <p class="muted" style="margin-bottom: 0">No lessons yet.</p>
    <#else>
      <table>
        <thead><tr><th>Rule</th><th>Signature</th><th>Status</th><th>Stats</th><#if canManageLessons!false><th></th></#if></tr></thead>
        <tbody>
          <#list lessons as l>
            <tr data-lesson="${l.signature}">
              <td>
                <div>${l.text}</div>
                <#if l.protocolSuggestion?has_content><div class="muted" style="font-size:12px">Protocol idea: ${l.protocolSuggestion}</div></#if>
              </td>
              <td><code>${l.signature}</code></td>
              <td><span class="status <#if l.approved>status-published<#else>status-draft</#if>"><#if l.approved>approved<#else>pending</#if></span></td>
              <td class="muted" style="font-size:12px;white-space:nowrap">${l.occurrences}× seen · ${l.uses}× used · ${l.repeats}× repeated</td>
              <#if canManageLessons!false>
                <td style="white-space:nowrap">
                  <#if !l.approved><form method="post" action="/admin/server/lessons/${l.id?c}/approve" style="display:inline;margin:0"><button type="submit" style="margin:0;padding:4px 10px">Approve</button></form></#if>
                  <form method="post" action="/admin/server/lessons/${l.id?c}/delete" style="display:inline;margin:0"><button type="submit" class="chip" style="margin:0">Delete</button></form>
                </td>
              </#if>
            </tr>
          </#list>
        </tbody>
      </table>
    </#if>
  </section>
  </#if>

  <form class="card" id="developer" method="post" action="/admin/server/debug" style="margin-top: 24px">
    <h2 style="margin-top: 0">Developer <@layout.uid "admin:server.developer"/></h2>
    <label class="toggle">
      <input type="checkbox" name="debugMode" value="on"<#if debugEnabled!false> checked</#if><#if !(isAdmin!false)> disabled</#if> style="width:auto">
      Show copyable AI reference IDs (<code>admin:…</code>) next to headings across the panel
    </label>
    <#if isAdmin!false>
      <div><button type="submit">Save developer settings</button></div>
    <#else>
      <p class="muted" style="margin-bottom:0">Only server admins can change developer settings.</p>
    </#if>
  </form>
</main>
</@layout.page>
