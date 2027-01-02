package org.joinmastodon.android.api;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ExternalHttpUtilsTest{

	private static final String AUTH_FALLBACK="Auth fallback.";
	private static final String NOT_FOUND_FALLBACK="Not found fallback.";

	@Test
	public void parseErrorDetailRespectsFieldPrecedence(){
		String allFields="{\"error_description\":\"  oauth desc  \",\"error\":{\"message\":\"nested msg\"},\"message\":\"top msg\",\"detail\":\"detail msg\"}";
		assertEquals("oauth desc", ExternalHttpUtils.parseErrorDetail(allFields, true));
		assertEquals("nested msg", ExternalHttpUtils.parseErrorDetail(allFields, false));

		String nestedAndTop="{\"error\":{\"message\":\"  nested error  \"},\"message\":\"top msg\",\"detail\":\"detail msg\"}";
		assertEquals("nested error", ExternalHttpUtils.parseErrorDetail(nestedAndTop, true));

		String primitiveErrorAndTop="{\"error\":\"  string error  \",\"message\":\"top msg\",\"detail\":\"detail msg\"}";
		assertEquals("string error", ExternalHttpUtils.parseErrorDetail(primitiveErrorAndTop, true));

		String messageAndDetail="{\"message\":\"  message error  \",\"detail\":\"detail msg\"}";
		assertEquals("message error", ExternalHttpUtils.parseErrorDetail(messageAndDetail, true));

		String detailOnly="{\"detail\":\"  detail error  \"}";
		assertEquals("detail error", ExternalHttpUtils.parseErrorDetail(detailOnly, true));

		// Error object without message falls through to message/detail.
		String errorObjNoMsg="{\"error\":{\"code\":123},\"detail\":\"fallback detail\"}";
		assertEquals("fallback detail", ExternalHttpUtils.parseErrorDetail(errorObjNoMsg, true));
	}

	@Test
	public void parseErrorDetailHandlesNullBlankAndMalformedInputs(){
		assertNull(ExternalHttpUtils.parseErrorDetail(null, true));
		assertNull(ExternalHttpUtils.parseErrorDetail("", true));
		assertNull(ExternalHttpUtils.parseErrorDetail("   ", true));
		assertNull(ExternalHttpUtils.parseErrorDetail("not json", true));
		assertNull(ExternalHttpUtils.parseErrorDetail("[1, 2, 3]", true));
		assertNull(ExternalHttpUtils.parseErrorDetail("{\"other\":\"value\"}", true));
	}

	@Test
	public void truncatesOverlongErrorDetailAtMaxLengthWithEllipsis(){
		StringBuilder exactBuilder=new StringBuilder();
		for(int i=0;i<ExternalHttpUtils.MAX_ERROR_MESSAGE_LENGTH;i++)
			exactBuilder.append('a');
		String exact=exactBuilder.toString();
		assertEquals(exact+" (HTTP 400)",
				ExternalHttpUtils.extractErrorMessage(400, "{\"message\":\""+exact+"\"}", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));

		String overlong=exact+"b";
		String extracted=ExternalHttpUtils.extractErrorMessage(400, "{\"message\":\""+overlong+"\"}", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK);
		String expectedDetail=overlong.substring(0, ExternalHttpUtils.MAX_ERROR_MESSAGE_LENGTH-1)+"…";
		assertEquals(ExternalHttpUtils.MAX_ERROR_MESSAGE_LENGTH, expectedDetail.length());
		assertEquals(expectedDetail+" (HTTP 400)", extracted);
	}

	@Test
	public void mapsFallbackMessagesByHttpStatusCode(){
		assertEquals(AUTH_FALLBACK, ExternalHttpUtils.extractErrorMessage(401, null, false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals(AUTH_FALLBACK, ExternalHttpUtils.extractErrorMessage(403, "", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals(NOT_FOUND_FALLBACK, ExternalHttpUtils.extractErrorMessage(404, "not json", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals("Rate limit exceeded (HTTP 429). Please try again shortly.",
				ExternalHttpUtils.extractErrorMessage(429, "{}", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals("Server error (HTTP 500). Please try again later.",
				ExternalHttpUtils.extractErrorMessage(500, null, false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals("Server error (HTTP 503). Please try again later.",
				ExternalHttpUtils.extractErrorMessage(503, "   ", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
		assertEquals("Request failed (HTTP 418).",
				ExternalHttpUtils.extractErrorMessage(418, "{\"message\":\"   \"}", false, AUTH_FALLBACK, NOT_FOUND_FALLBACK));
	}

	@Test
	public void clientDelegatesPreserveDistinctErrorDescriptionAndFallbacks(){
		String oauthBody="{\"error_description\":\"Invalid client secret\",\"error\":\"invalid_client\"}";
		assertEquals("Invalid client secret (HTTP 401)", ReadLaterClient.extractErrorMessage(401, oauthBody));
		assertEquals("invalid_client (HTTP 401)", AltTextGeneratorClient.extractErrorMessage(401, oauthBody));

		assertEquals("Authentication failed (HTTP 401). Check your API key.",
				AltTextGeneratorClient.extractErrorMessage(401, null));
		assertEquals("Authentication failed (HTTP 403). Check your API key.",
				AltTextGeneratorClient.extractErrorMessage(403, ""));
		assertEquals("Endpoint or model not found (HTTP 404). Check your API URL and selected model.",
				AltTextGeneratorClient.extractErrorMessage(404, null));

		assertEquals("Authentication failed (HTTP 401). Check your credentials.",
				ReadLaterClient.extractErrorMessage(401, null));
		assertEquals("Authentication failed (HTTP 403). Check your credentials.",
				ReadLaterClient.extractErrorMessage(403, ""));
		assertEquals("Endpoint not found (HTTP 404). Check your server URL.",
				ReadLaterClient.extractErrorMessage(404, null));
		assertTrue(ReadLaterClient.extractErrorMessage(502, "").contains("Server error (HTTP 502)"));
	}

	@Test
	public void parseStrictHttpsUrlDefaultOverloadValidatesAndTrims(){
		HttpUrl bare=ExternalHttpUtils.parseStrictHttpsUrl("  HTTPS://Example.COM/api///  ");
		assertNotNull(bare);
		assertEquals("https://example.com/api", bare.toString());

		HttpUrl withPort=ExternalHttpUtils.parseStrictHttpsUrl("https://example.com:8443/v1/");
		assertNotNull(withPort);
		assertEquals("https://example.com:8443/v1", withPort.toString());

		assertNull(ExternalHttpUtils.parseStrictHttpsUrl(null));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl(""));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("   "));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https:///"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("http://example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("ftp://example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://my server.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://[bad"));
	}

	@Test
	public void parseStrictHttpsUrlRejectsCredentialsRegardlessOfFlags(){
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://user:pass@example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://user@example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://:pass@example.com"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://user:pass@example.com?k=v#frag", false, true, true));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://user@example.com", true, true, true));
	}

	@Test
	public void parseStrictHttpsUrlRespectsTrailingSlashQueryAndFragmentFlags(){
		// Default overload rejects query and fragment.
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://example.com/hook?token=abc"));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://example.com/hook#section"));

		// Webhook mode: preserve trailing slash, allow query, reject fragment.
		HttpUrl webhook=ExternalHttpUtils.parseStrictHttpsUrl("https://hooks.example.com/v1/?token=abc", false, true, false);
		assertNotNull(webhook);
		assertEquals("https://hooks.example.com/v1/?token=abc", webhook.toString());

		HttpUrl webhookTrailingSlash=ExternalHttpUtils.parseStrictHttpsUrl("https://hooks.example.com/v1/", false, true, false);
		assertNotNull(webhookTrailingSlash);
		assertEquals("https://hooks.example.com/v1/", webhookTrailingSlash.toString());

		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://hooks.example.com/v1?token=abc#frag", false, true, false));
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https:///", false, true, false));

		// Origin mode: strip trailing slashes, allow query and fragment.
		HttpUrl origin=ExternalHttpUtils.parseStrictHttpsUrl("https://scrobble.example.com/user?x=1#top", true, true, true);
		assertNotNull(origin);
		assertEquals("scrobble.example.com", origin.host());
		assertEquals("x=1", origin.encodedQuery());
		assertEquals("top", origin.fragment());

		// Fragment allowed while query rejected.
		HttpUrl fragmentOnly=ExternalHttpUtils.parseStrictHttpsUrl("https://example.com/path#frag", true, false, true);
		assertNotNull(fragmentOnly);
		assertEquals("frag", fragmentOnly.fragment());
		assertNull(ExternalHttpUtils.parseStrictHttpsUrl("https://example.com/path?a=1#frag", true, false, true));
	}

	@Test
	public void readCappedHandlesEmptyUtf8BoundaryAndOversize() throws IOException{
		assertEquals("", ExternalHttpUtils.readCapped(new ByteArrayInputStream(new byte[0]), 0));

		String utf8="héllo 🌍";
		byte[] utf8Bytes=utf8.getBytes(StandardCharsets.UTF_8);
		assertEquals(utf8, ExternalHttpUtils.readCapped(new ByteArrayInputStream(utf8Bytes), utf8Bytes.length));

		// Multi-chunk input exceeding the 8192-byte internal buffer succeeds at exact boundary.
		byte[] exactLarge=new byte[10000];
		Arrays.fill(exactLarge, (byte) 'x');
		assertEquals(10000, ExternalHttpUtils.readCapped(new ByteArrayInputStream(exactLarge), 10000).length());

		// One byte over maxBytes throws IOException.
		boolean threwSmall=false;
		try{
			ExternalHttpUtils.readCapped(new ByteArrayInputStream(new byte[65]), 64);
		}catch(IOException expected){
			threwSmall=true;
			assertEquals("Response exceeds 64 bytes", expected.getMessage());
		}
		assertTrue(threwSmall);

		boolean threwLarge=false;
		try{
			ExternalHttpUtils.readCapped(new ByteArrayInputStream(new byte[10001]), 10000);
		}catch(IOException expected){
			threwLarge=true;
			assertEquals("Response exceeds 10000 bytes", expected.getMessage());
		}
		assertTrue(threwLarge);
	}
}
