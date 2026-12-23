package org.joinmastodon.android.api.requests.oauth;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.api.session.AccountActivationInfo;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.InstanceV1;
import org.joinmastodon.android.model.InstanceV2;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;

import okhttp3.HttpUrl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for Mastodon 5.0 OAuth sign-up ({@code registrations.oauth},
 * {@code /oauth/authorize?prompt=create}, and {@code Account.State} / {@code allow_nonfunctional}).
 */
public class OAuthSignupTest{

	private static final Gson GSON=new GsonBuilder()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.create();

	@Test
	public void buildsStandardLoginAuthorizeUrlWithoutPromptCreate(){
		String url=OAuthAuthorizeUrl.build(
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push",
				"state-nonce-1", "challenge-value-1", false, null);
		HttpUrl parsed=HttpUrl.parse(url);
		assertNotNull(parsed);
		assertEquals("https", parsed.scheme());
		assertEquals("mastodon.social", parsed.host());
		assertEquals("/oauth/authorize", parsed.encodedPath());
		assertEquals("code", parsed.queryParameter("response_type"));
		assertEquals("cid123", parsed.queryParameter("client_id"));
		assertEquals("mammut-android-auth://callback", parsed.queryParameter("redirect_uri"));
		assertEquals("read write follow push", parsed.queryParameter("scope"));
		assertEquals("state-nonce-1", parsed.queryParameter("state"));
		assertEquals("challenge-value-1", parsed.queryParameter("code_challenge"));
		assertEquals("S256", parsed.queryParameter("code_challenge_method"));
		assertNull(parsed.queryParameter("prompt"));
		assertNull(parsed.queryParameter("invite_code"));
	}

	@Test
	public void buildsMastodon5SignupAuthorizeUrlWithPromptCreateAndInviteCode(){
		String url=OAuthAuthorizeUrl.build(
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push",
				"state-nonce-2", "challenge-value-2", true, " INV-42 ");
		HttpUrl parsed=HttpUrl.parse(url);
		assertNotNull(parsed);
		assertEquals("state-nonce-2", parsed.queryParameter("state"));
		assertEquals("challenge-value-2", parsed.queryParameter("code_challenge"));
		assertEquals("S256", parsed.queryParameter("code_challenge_method"));
		assertEquals("create", parsed.queryParameter("prompt"));
		assertEquals("INV-42", parsed.queryParameter("invite_code"));

		String noInvite=OAuthAuthorizeUrl.build(
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push",
				"state-nonce-3", "challenge-value-3", true, "   ");
		HttpUrl parsedNoInvite=HttpUrl.parse(noInvite);
		assertNotNull(parsedNoInvite);
		assertEquals("state-nonce-3", parsedNoInvite.queryParameter("state"));
		assertEquals("challenge-value-3", parsedNoInvite.queryParameter("code_challenge"));
		assertEquals("S256", parsedNoInvite.queryParameter("code_challenge_method"));
		assertEquals("create", parsedNoInvite.queryParameter("prompt"));
		assertNull(parsedNoInvite.queryParameter("invite_code"));
	}

	@Test
	public void rejectsMissingStateOrCodeChallengeWhenBuildingAuthorizeUrl(){
		for(String badState : new String[]{null, ""}){
			try{
				OAuthAuthorizeUrl.build(
						"mastodon.social", "cid123", "mammut-android-auth://callback", "read",
						badState, "challenge", false, null);
				throw new AssertionError("Expected IllegalArgumentException for missing state");
			}catch(IllegalArgumentException expected){
				// expected
			}
		}

		for(String badChallenge : new String[]{null, ""}){
			try{
				OAuthAuthorizeUrl.build(
						"mastodon.social", "cid123", "mammut-android-auth://callback", "read",
						"state", badChallenge, false, null);
				throw new AssertionError("Expected IllegalArgumentException for missing code_challenge");
			}catch(IllegalArgumentException expected){
				// expected
			}
		}

		for(String badVerifier : new String[]{null, ""}){
			try{
				OAuthAuthorizeUrl.deriveCodeChallenge(badVerifier);
				throw new AssertionError("Expected IllegalArgumentException for missing code_verifier");
			}catch(IllegalArgumentException expected){
				// expected
			}
		}
	}

	@Test
	public void derivesPkceS256CodeChallengePerRfc7636(){
		// RFC 7636 Appendix B test vector
		String verifier="dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
		String expectedChallenge="E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
		assertEquals(expectedChallenge, OAuthAuthorizeUrl.deriveCodeChallenge(verifier));
	}

	@Test
	public void generatesUrlSafeUnpaddedRandomTokens(){
		String first=OAuthAuthorizeUrl.generateRandomToken();
		String second=OAuthAuthorizeUrl.generateRandomToken();
		assertEquals(43, first.length());
		assertEquals(43, second.length());
		assertTrue(first.matches("^[A-Za-z0-9_-]{43}$"));
		assertTrue(second.matches("^[A-Za-z0-9_-]{43}$"));
		assertFalse(first.equals(second));
	}

	@Test
	public void validatesOAuthStateCallbackInConstantTime(){
		String expected="expected-state-token-123";
		assertTrue(OAuthAuthorizeUrl.isStateValid(expected, "expected-state-token-123"));
		assertFalse(OAuthAuthorizeUrl.isStateValid(expected, null));
		assertFalse(OAuthAuthorizeUrl.isStateValid(expected, ""));
		assertFalse(OAuthAuthorizeUrl.isStateValid(expected, "wrong-state-token-123"));
		assertFalse(OAuthAuthorizeUrl.isStateValid(expected, "expected-state-token-12"));
		assertFalse(OAuthAuthorizeUrl.isStateValid(expected, "expected-state-token-1234"));
		assertFalse(OAuthAuthorizeUrl.isStateValid(null, expected));
		assertFalse(OAuthAuthorizeUrl.isStateValid("", expected));
		assertFalse(OAuthAuthorizeUrl.isStateValid(null, null));
	}

	@Test
	public void serializesCodeVerifierInGetOauthTokenRequest(){
		GetOauthToken.Request authCodeReq=new GetOauthToken.Request(
				"cid123", "secret456", "authcode789", GetOauthToken.GrantType.AUTHORIZATION_CODE,
				null, "mammut-android-auth://callback", "verifier-abc");
		String authCodeJson=GSON.toJson(authCodeReq);
		assertTrue(authCodeJson.contains("\"code_verifier\":\"verifier-abc\""));
		assertTrue(authCodeJson.contains("\"grant_type\":\"authorization_code\""));

		GetOauthToken.Request clientCredsReq=new GetOauthToken.Request(
				"cid123", "secret456", null, GetOauthToken.GrantType.CLIENT_CREDENTIALS,
				"read write follow push", null, null);
		String clientCredsJson=GSON.toJson(clientCredsReq);
		assertFalse(clientCredsJson.contains("code_verifier"));
		assertTrue(clientCredsJson.contains("\"grant_type\":\"client_credentials\""));
	}

	@Test
	public void detectsOAuthSignupCapabilityFromInstanceV2(){
		String v5Json="{"
				+"\"domain\":\"mastodon.social\","
				+"\"title\":\"Mastodon\","
				+"\"description\":\"Server\","
				+"\"version\":\"5.0.0\","
				+"\"registrations\":{\"enabled\":true,\"approval_required\":false,\"oauth\":true}"
				+"}";
		InstanceV2 v5=GSON.fromJson(v5Json, InstanceV2.class);
		assertTrue(v5.supportsOAuthSignup());

		String v4Json="{"
				+"\"domain\":\"legacy.social\","
				+"\"title\":\"Legacy\","
				+"\"description\":\"Server\","
				+"\"version\":\"4.5.0\","
				+"\"registrations\":{\"enabled\":true,\"approval_required\":false}"
				+"}";
		InstanceV2 v4=GSON.fromJson(v4Json, InstanceV2.class);
		assertFalse(v4.supportsOAuthSignup());

		assertFalse(new InstanceV1().supportsOAuthSignup());
	}

	@Test
	public void deserializesAccountStateAndClassifiesPendingVsBlockedStates(){
		String pendingConfirmJson="{"
				+"\"id\":\"42\",\"username\":\"alice\",\"acct\":\"alice\","
				+"\"state\":{\"functional\":false,\"confirmed\":false,\"approved\":true,"
				+"\"error\":\"Please confirm your e-mail address\",\"error_code\":\"pending_confirmation\"}"
				+"}";
		Account pendingConfirm=GSON.fromJson(pendingConfirmJson, Account.class);
		assertFalse(pendingConfirm.isFunctional());
		assertNotNull(pendingConfirm.state);
		assertTrue(pendingConfirm.state.isPendingActivation());
		assertFalse(pendingConfirm.state.isPendingApproval());
		assertEquals("Please confirm your e-mail address", pendingConfirm.state.error);

		AccountActivationInfo confirmInfo=AccountActivationInfo.fromOAuthAccountState(pendingConfirm.state, 1000L);
		assertTrue(confirmInfo.oauthSignup);
		assertFalse(confirmInfo.isPendingApprovalOnly());

		String pendingApprovalJson="{"
				+"\"id\":\"42\",\"username\":\"alice\",\"acct\":\"alice\","
				+"\"state\":{\"functional\":false,\"confirmed\":true,\"approved\":false,"
				+"\"error\":\"Your account is awaiting approval\",\"error_code\":\"pending_approval\"}"
				+"}";
		Account pendingApproval=GSON.fromJson(pendingApprovalJson, Account.class);
		assertFalse(pendingApproval.isFunctional());
		assertTrue(pendingApproval.state.isPendingActivation());
		assertTrue(pendingApproval.state.isPendingApproval());

		confirmInfo.applyAccountState(pendingApproval.state);
		assertTrue(confirmInfo.isPendingApprovalOnly());
		assertEquals("Your account is awaiting approval", confirmInfo.stateError);

		String suspendedJson="{"
				+"\"id\":\"42\",\"username\":\"alice\",\"acct\":\"alice\","
				+"\"state\":{\"functional\":false,\"confirmed\":true,\"approved\":true,"
				+"\"error\":\"Your account has been suspended\",\"error_code\":\"account_suspended\"}"
				+"}";
		Account suspended=GSON.fromJson(suspendedJson, Account.class);
		assertFalse(suspended.isFunctional());
		assertFalse(suspended.state.isPendingActivation());

		String activeJson="{\"id\":\"42\",\"username\":\"alice\",\"acct\":\"alice\"}";
		Account active=GSON.fromJson(activeJson, Account.class);
		assertTrue(active.isFunctional());
	}
}
