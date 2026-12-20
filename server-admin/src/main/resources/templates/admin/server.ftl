<#import "_layout.ftl" as layout>
<@layout.page title="Server settings" user=user role=role>
<main class="wide">
  <div class="editor-head">
    <h1>Server settings <@layout.uid "admin:server.header"/></h1>
    <#if notice?has_content><span class="ok header-notice">${notice}</span></#if>
  </div>
  <p class="muted" style="margin-top:0">Shared across every app on this server. AI providers, AI lessons and agent tokens live on the <a href="/admin/agents">Agents</a> page.</p>

  <form class="card" id="developer" method="post" action="/admin/server/debug">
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
