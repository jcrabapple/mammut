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
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push", false, null);
		HttpUrl parsed=HttpUrl.parse(url);
		assertNotNull(parsed);
		assertEquals("https", parsed.scheme());
		assertEquals("mastodon.social", parsed.host());
		assertEquals("/oauth/authorize", parsed.encodedPath());
		assertEquals("code", parsed.queryParameter("response_type"));
		assertEquals("cid123", parsed.queryParameter("client_id"));
		assertEquals("mammut-android-auth://callback", parsed.queryParameter("redirect_uri"));
		assertEquals("read write follow push", parsed.queryParameter("scope"));
		assertNull(parsed.queryParameter("prompt"));
		assertNull(parsed.queryParameter("invite_code"));
	}

	@Test
	public void buildsMastodon5SignupAuthorizeUrlWithPromptCreateAndInviteCode(){
		String url=OAuthAuthorizeUrl.build(
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push", true, " INV-42 ");
		HttpUrl parsed=HttpUrl.parse(url);
		assertNotNull(parsed);
		assertEquals("create", parsed.queryParameter("prompt"));
		assertEquals("INV-42", parsed.queryParameter("invite_code"));

		String noInvite=OAuthAuthorizeUrl.build(
				"mastodon.social", "cid123", "mammut-android-auth://callback", "read write follow push", true, "   ");
		HttpUrl parsedNoInvite=HttpUrl.parse(noInvite);
		assertNotNull(parsedNoInvite);
		assertEquals("create", parsedNoInvite.queryParameter("prompt"));
		assertNull(parsedNoInvite.queryParameter("invite_code"));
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
