<#-- HTMX fragment of GET …/visual/lists: the options of a repeat's Items (paths of lists in the data). -->
<#list lists as l><option value="${l.path}">${l.sample}</option></#list>
