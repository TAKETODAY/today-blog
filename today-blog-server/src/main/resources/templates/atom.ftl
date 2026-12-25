<#-- @ftlvariable name="atom" type="cn.taketoday.blog.model.feed.Atom" -->
<#-- @ftlvariable name="author" type="cn.taketoday.blog.model.Blogger" -->
<#-- @ftlvariable name="settings" type="java.util.Map" -->
<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom">
  <title>${settings['site.name']}</title>
  <id>${settings['site.host']}</id>
  <subtitle>${settings['site.subTitle']!''}</subtitle>
  <author>
    <name>${author.name}</name>
  </author>
  <updated>${atom.updated?number_to_datetime}</updated>
  <link rel="alternate" type="text/html" href="${settings['site.host']}"/>
  <link rel="self" type="application/atom+xml" href="${settings['site.host']}/feed.atom"/>
  <generator>${settings['site.version']!''}</generator>
  <copyright><![CDATA[${settings['site.copyright']!''}]]></copyright>
    <#list atom.entries as entry>
      <entry>
        <title>${entry.title}</title>
          <#if entry.image ??>
            <image>
              <url>${entry.image}</url>
            </image>
          </#if>
        <link rel="alternate" type="text/html" href="${settings['site.host']}/articles/${entry.uri}"/>
        <id>${settings['site.host']}/articles/${entry.uri}</id>
        <published>${entry.published}</published>
        <updated>${entry.updated}</updated>
        <summary>
          <![CDATA[${entry.summary}]]>
        </summary>
          <#list entry.categories as category>
            <category term="${category}" href="${settings['site.host']}/tags/${category}"/>
          </#list>
      </entry>
    </#list>
</feed>
