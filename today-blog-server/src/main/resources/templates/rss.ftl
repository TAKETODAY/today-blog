<#-- @ftlvariable name="rss" type="cn.taketoday.blog.model.feed.Rss" -->
<#-- @ftlvariable name="author" type="cn.taketoday.blog.model.Blogger" -->
<#-- @ftlvariable name="settings" type="java.util.Map" -->
<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom">
  <channel>
    <title>${settings['site.name']}</title>
    <link>${settings['site.host']}</link>
    <atom:link href="${settings['site.host']}/feed.rss" rel="self" type="application/rss+xml"/>
    <language>zh_CN</language>
    <description>${settings['site.subTitle']!''}</description>
    <webMaster>${author.email}</webMaster>
    <managingEditor>${author.email}</managingEditor>
    <generator>${settings['site.version']!''}</generator>
    <lastBuildDate>${rss.lastBuildDate?number_to_datetime}</lastBuildDate>
    <copyright><![CDATA[${settings['site.copyright']!''}]]></copyright>
      <#list rss.items as item>
        <item>
          <title>${item.title}</title>
            <#if item.image ??>
              <image>
                <url>${item.image}</url>
              </image>
            </#if>
          <author>${author.name}</author>
          <link>${settings['site.host']}/articles/${item.uri}</link>
          <description><![CDATA[${item.summary}]]></description>
          <pubDate>${item.pubDate?number_to_datetime}</pubDate>
          <guid>${settings['site.host']}/articles/${item.uri}</guid>
            <#list item.categories as category>
              <category>${category}</category>
            </#list>
        </item>
      </#list>
  </channel>
</rss>
