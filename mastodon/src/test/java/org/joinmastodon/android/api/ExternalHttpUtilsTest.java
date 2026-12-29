package org.joinmastodon.android.api;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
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
}
