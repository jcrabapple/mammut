package org.joinmastodon.android.api.requests.oauth;

import androidx.annotation.Nullable;
import okhttp3.HttpUrl;

/**
 * MAMMUT: Pure builder for Mastodon OAuth {@code /oauth/authorize} URLs, supporting Mastodon 5.0
 * OAuth sign-up ({@code prompt=create} and optional {@code invite_code}).
 */
public final class OAuthAuthorizeUrl{
	private OAuthAuthorizeUrl(){}

	public static String build(
			String domain,
			String clientId,
			String redirectUri,
			String scope,
			boolean isSignup,
			@Nullable String inviteCode){
		HttpUrl base=HttpUrl.parse("https://"+domain);
		if(base==null)
			throw new IllegalArgumentException("Invalid instance domain: "+domain);
		HttpUrl.Builder builder=base.newBuilder()
				.encodedPath("/oauth/authorize")
				.addQueryParameter("response_type", "code")
				.addQueryParameter("client_id", clientId)
				.addQueryParameter("redirect_uri", redirectUri)
				.addQueryParameter("scope", scope);
		if(isSignup){
			builder.addQueryParameter("prompt", "create");
			if(inviteCode!=null){
				String trimmed=inviteCode.trim();
				if(!trimmed.isEmpty())
					builder.addQueryParameter("invite_code", trimmed);
			}
		}
		return builder.build().toString();
	}
}
