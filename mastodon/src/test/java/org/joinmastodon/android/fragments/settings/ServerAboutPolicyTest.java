package org.joinmastodon.android.fragments.settings;

import org.joinmastodon.android.fragments.settings.SettingsServerAboutFragment.ServerAboutPolicy;
import org.joinmastodon.android.fragments.settings.SettingsServerAboutFragment.ServerAboutPolicy.NavAction;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Regression tests for Fix 6 of the 1.3.5 audit (docs/AUDIT-1.3.5-TRIAGE.md §Fix 6),
 * LOW S1.5: the server-about WebView disables JS, only https/http/mailto schemes are
 * ever dispatched, and instance-controlled HTML is sanitized before rendering.
 */
public class ServerAboutPolicyTest{
	@Test
	public void httpsOpensExternalBrowser(){
		assertEquals(NavAction.OPEN_BROWSER, ServerAboutPolicy.actionFor("https"));
	}

	@Test
	public void httpOpensExternalBrowser(){
		assertEquals(NavAction.OPEN_BROWSER, ServerAboutPolicy.actionFor("http"));
	}

	@Test
	public void mailtoMayBeDispatched(){
		assertEquals(NavAction.DISPATCH, ServerAboutPolicy.actionFor("mailto"));
	}

	@Test
	public void javascriptSchemeIsNeverDispatched(){
		assertEquals(NavAction.IGNORE, ServerAboutPolicy.actionFor("javascript"));
	}

	@Test
	public void telSchemeIsNeverDispatched(){
		assertEquals(NavAction.IGNORE, ServerAboutPolicy.actionFor("tel"));
	}

	@Test
	public void fileSchemeIsNeverDispatched(){
		assertEquals(NavAction.IGNORE, ServerAboutPolicy.actionFor("file"));
	}

	@Test
	public void intentSchemeIsNeverDispatched(){
		assertEquals(NavAction.IGNORE, ServerAboutPolicy.actionFor("intent"));
	}

	@Test
	public void nullSchemeIsNeverDispatched(){
		assertEquals(NavAction.IGNORE, ServerAboutPolicy.actionFor(null));
	}

	@Test
	public void schemeMatchIsCaseInsensitive(){
		assertEquals(NavAction.OPEN_BROWSER, ServerAboutPolicy.actionFor("HTTPS"));
	}

	@Test
	public void sanitizeStripsScriptBlocks(){
		String out=ServerAboutPolicy.sanitizeHtml("<p>hi</p><script>alert(1)</script>");
		assertFalse(out.contains("<script"));
		assertFalse(out.contains("alert"));
		assertTrue(out.contains("<p>hi</p>"));
	}

	@Test
	public void sanitizeStripsScriptTagsWithoutClose(){
		String out=ServerAboutPolicy.sanitizeHtml("<script src=\"https://evil.example/x.js\">");
		assertFalse(out.toLowerCase().contains("script"));
	}

	@Test
	public void sanitizeStripsInlineEventHandlers(){
		String out=ServerAboutPolicy.sanitizeHtml("<img src=\"https://x/y.png\" onerror=\"alert(1)\">");
		assertFalse(out.contains("onerror"));
	}

	@Test
	public void sanitizeNeutralizesJavascriptUrls(){
		String out=ServerAboutPolicy.sanitizeHtml("<a href=\"javascript:alert(1)\">click</a>");
		assertFalse(out.contains("javascript:"));
	}

	@Test
	public void sanitizeStripsIframesAndObjects(){
		String out=ServerAboutPolicy.sanitizeHtml("<iframe src=\"https://evil\"></iframe><object data=\"x\"></object><p>ok</p>");
		assertFalse(out.contains("<iframe"));
		assertFalse(out.contains("<object"));
		assertTrue(out.contains("<p>ok</p>"));
	}

	@Test
	public void sanitizeHandlesNull(){
		assertEquals("", ServerAboutPolicy.sanitizeHtml(null));
	}

	@Test
	public void sanitizeKeepsBenignMarkup(){
		String html="<h2>Rules</h2><p>No <b>spam</b>, <a href=\"https://example.social/about\">details</a></p><ul><li>one</li></ul>";
		assertEquals(html, ServerAboutPolicy.sanitizeHtml(html));
	}

	@Test
	public void sanitizeStripsStyleTagsAndInlineStylesAndHttpImages(){
		String out=ServerAboutPolicy.sanitizeHtml(
				"<style>body{display:none}</style><div style=\"position:fixed;inset:0\">hi</div><img src=\"http://tracker.example/p.png\">");
		assertFalse(out.contains("<style"));
		assertFalse(out.contains("display:none"));
		assertFalse(out.contains("position:fixed"));
		assertFalse(out.contains("http://tracker.example"));
		assertTrue(out.contains("<div>hi</div>"));
	}

	@Test
	public void resolveLanguageSelectsFirstValidBcp47Tag(){
		assertEquals("en", ServerAboutPolicy.resolveLanguage(List.of("en", "de"), Locale.FRANCE));
		assertEquals("zh-Hans", ServerAboutPolicy.resolveLanguage(List.of("zh-Hans"), Locale.US));
		assertEquals("es-419", ServerAboutPolicy.resolveLanguage(List.of("es-419"), Locale.US));
		assertEquals("pt-BR", ServerAboutPolicy.resolveLanguage(List.of("pt-br"), Locale.US));
		assertEquals("ast", ServerAboutPolicy.resolveLanguage(List.of("ast"), Locale.US));
	}

	@Test
	public void resolveLanguageSkipsMalformedEntriesAndFallsBackToLocale(){
		List<String> mixed=Arrays.asList(null, "", "   ", "en\" onclick=\"alert(1)", "en_US", "und", "123", "ja-JP");
		assertEquals("ja-JP", ServerAboutPolicy.resolveLanguage(mixed, Locale.US));

		List<String> allInvalid=Arrays.asList(null, "", "en\" onload=\"x", "en<>", "en_US", "und", "en--US", "a");
		assertEquals("fr-FR", ServerAboutPolicy.resolveLanguage(allInvalid, Locale.FRANCE));
		assertEquals("de-DE", ServerAboutPolicy.resolveLanguage(Collections.emptyList(), Locale.GERMANY));
		assertEquals("de-DE", ServerAboutPolicy.resolveLanguage(null, Locale.GERMANY));
	}

	@Test
	public void resolveLanguageHandlesNullOrRootFallbackLocale(){
		assertEquals("en", ServerAboutPolicy.resolveLanguage(Collections.emptyList(), Locale.ROOT));
		assertEquals("en", ServerAboutPolicy.resolveLanguage(null, null));
	}

	@Test
	public void escapeHtmlEscapesSpecialCharacters(){
		assertEquals("", ServerAboutPolicy.escapeHtml(null));
		assertEquals("", ServerAboutPolicy.escapeHtml(""));
		assertEquals(
				"&lt;script&gt;alert(&quot;x&quot; &amp; &#39;y&#39;)&lt;/script&gt;",
				ServerAboutPolicy.escapeHtml("<script>alert(\"x\" & 'y')</script>"));
	}

	@Test
	public void buildDocumentTitleUsesDomainThenTitleAndEscapesHtml(){
		assertEquals("About — mastodon.social", ServerAboutPolicy.buildDocumentTitle("About", "mastodon.social", "Mastodon"));
		assertEquals("About — Cats &amp; Dogs", ServerAboutPolicy.buildDocumentTitle("About", "  ", "Cats & Dogs"));
		assertEquals("About", ServerAboutPolicy.buildDocumentTitle("About", null, ""));
		assertEquals(
				"About — &lt;/title&gt;&lt;script&gt;alert(1)&lt;/script&gt;",
				ServerAboutPolicy.buildDocumentTitle("About", null, "</title><script>alert(1)</script>"));
	}

	@Test
	public void renderTemplateDoesNotReExpandSubstitutedPlaceholders(){
		String template="<html lang=\"{{lang}}\"><head><title>{{title}}</title></head><body>{{content}}</body></html>";
		Map<String, String> params=new HashMap<>();
		params.put("lang", "en");
		params.put("title", "About — {{content}}");
		params.put("content", "<p>{{title}}</p>");
		assertEquals(
				"<html lang=\"en\"><head><title>About — {{content}}</title></head><body><p>{{title}}</p></body></html>",
				ServerAboutPolicy.renderTemplate(template, params));
	}

	@Test
	public void serverAboutTemplateIncludesLangTitleAndUnderlinedLinks() throws Exception{
		Path templatePath=Path.of("src/main/assets/server_about_template.htm");
		String template=new String(Files.readAllBytes(templatePath), StandardCharsets.UTF_8);
		assertTrue(template.contains("<html lang=\"{{lang}}\">"));
		assertTrue(template.contains("<title>{{title}}</title>"));
		assertTrue(template.contains("Content-Security-Policy"));
		assertTrue(template.contains("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"));
		assertTrue(template.contains("text-decoration: underline;"));
		assertTrue(template.contains("text-underline-offset: 2px;"));
		assertFalse(template.contains("text-decoration: none;"));
		assertTrue(template.contains("max-width: 100%;"));
		assertTrue(template.contains("height: auto;"));
		assertTrue(template.contains("white-space: pre-wrap;"));
		assertTrue(template.contains("overflow-wrap: anywhere;"));
		assertFalse(template.contains("overflow: hidden"));
	}

	@Test
	public void pinkLightPrimaryMeetsWcagContrastOnSurface() throws Exception{
		Path colorsPath=Path.of("src/main/res/values/colors_custom.xml");
		String colorsXml=new String(Files.readAllBytes(colorsPath), StandardCharsets.UTF_8);
		int pinkPrimary600=parseColorHex(colorsXml, "pink_primary_600");
		int gray25=parseColorHex(colorsXml, "gray_25");
		double contrastRatio=contrastRatio(pinkPrimary600, gray25);
		assertTrue("Expected pink_primary_600 contrast >= 4.5:1 on gray_25, got "+contrastRatio, contrastRatio>=4.5);
	}

	private static int parseColorHex(String xml, String colorName){
		Pattern pattern=Pattern.compile("<color\\s+name=\""+Pattern.quote(colorName)+"\">#([0-9a-fA-F]{6})</color>");
		Matcher matcher=pattern.matcher(xml);
		assertTrue("Missing color resource: "+colorName, matcher.find());
		return Integer.parseInt(matcher.group(1), 16);
	}

	private static double contrastRatio(int colorA, int colorB){
		double lumA=relativeLuminance(colorA);
		double lumB=relativeLuminance(colorB);
		double lighter=Math.max(lumA, lumB);
		double darker=Math.min(lumA, lumB);
		return (lighter+0.05)/(darker+0.05);
	}

	private static double relativeLuminance(int rgb){
		double r=linearizeChannel(((rgb >> 16) & 0xFF)/255.0);
		double g=linearizeChannel(((rgb >> 8) & 0xFF)/255.0);
		double b=linearizeChannel((rgb & 0xFF)/255.0);
		return 0.2126*r+0.7152*g+0.0722*b;
	}

	private static double linearizeChannel(double c){
		return c<=0.04045 ? c/12.92 : Math.pow((c+0.055)/1.055, 2.4);
	}
}
