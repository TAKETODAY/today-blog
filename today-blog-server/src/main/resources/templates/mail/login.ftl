<#ftl output_format="HTML" auto_esc=true>
<!DOCTYPE html>
<html lang="zh-CN">
<head><meta charset="UTF-8"><title>博客后台登录提醒</title></head>
<body>
<h2>博客后台登录成功</h2>
<p>登录方式：<#if method == "password">密码<#elseif method == "passkey">Passkey<#else>${method}</#if></p>
<p>登录时间（UTC）：${loginTime}</p>
<#if ip?has_content>
<p>来源 IP：${ip}</p>
</#if>
<#if userAgent?has_content>
<p>浏览器：${userAgent}</p>
</#if>
<p>如果不是您本人操作，请前往后台撤销陌生会话并检查账号安全。</p>
</body>
</html>
