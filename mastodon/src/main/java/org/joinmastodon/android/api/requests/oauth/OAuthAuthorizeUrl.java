package org.joinmastodon.android.api.requests.oauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

import androidx.annotation.Nullable;
import okhttp3.HttpUrl;

/**
 * MAMMUT: Pure builder for Mastodon OAuth {@code /oauth/authorize} URLs, supporting Mastodon 5.0
 * OAuth sign-up ({@code prompt=create} and optional {@code invite_code}), OAuth {@code state},
 * and PKCE {@code S256}.
 */
public final class OAuthAuthorizeUrl{
	private static final int TOKEN_BYTE_LENGTH=32;
	private static final SecureRandom SECURE_RANDOM=new SecureRandom();
	private static final char[] BASE64_URL_ALPHABET=
			"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

	private OAuthAuthorizeUrl(){}

	public static String generateRandomToken(){
		byte[] bytes=new byte[TOKEN_BYTE_LENGTH];
		SECURE_RANDOM.nextBytes(bytes);
		return base64UrlNoPadding(bytes);
	}

	public static String deriveCodeChallenge(String codeVerifier){
		if(codeVerifier==null || codeVerifier.isEmpty())
			throw new IllegalArgumentException("PKCE code_verifier must not be empty");
		try{
			MessageDigest digest=MessageDigest.getInstance("SHA-256");
			byte[] hash=digest.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
			return base64UrlNoPadding(hash);
		}catch(NoSuchAlgorithmException x){
			throw new IllegalStateException("SHA-256 not available", x);
		}
	}

	public static boolean isStateValid(@Nullable String expectedState, @Nullable String receivedState){
		if(expectedState==null || expectedState.isEmpty() || receivedState==null || receivedState.isEmpty())
			return false;
		return MessageDigest.isEqual(
				expectedState.getBytes(StandardCharsets.UTF_8),
				receivedState.getBytes(StandardCharsets.UTF_8));
	}

	public static String build(
			String domain,
			String clientId,
			String redirectUri,
			String scope,
			String state,
			String codeChallenge,
			boolean isSignup,
			@Nullable String inviteCode){
		if(state==null || state.isEmpty())
			throw new IllegalArgumentException("OAuth state must not be empty");
		if(codeChallenge==null || codeChallenge.isEmpty())
			throw new IllegalArgumentException("PKCE code_challenge must not be empty");
		HttpUrl base=HttpUrl.parse("https://"+domain);
		if(base==null)
			throw new IllegalArgumentException("Invalid instance domain: "+domain);
		HttpUrl.Builder builder=base.newBuilder()
				.encodedPath("/oauth/authorize")
				.addQueryParameter("response_type", "code")
				.addQueryParameter("client_id", clientId)
				.addQueryParameter("redirect_uri", redirectUri)
				.addQueryParameter("scope", scope)
				.addQueryParameter("state", state)
				.addQueryParameter("code_challenge", codeChallenge)
				.addQueryParameter("code_challenge_method", "S256");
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

	private static String base64UrlNoPadding(byte[] input){
		StringBuilder out=new StringBuilder((input.length*4+2)/3);
		int i=0;
		while(i+3<=input.length){
			int chunk=((input[i] & 0xFF) << 16) | ((input[i+1] & 0xFF) << 8) | (input[i+2] & 0xFF);
			out.append(BASE64_URL_ALPHABET[(chunk >>> 18) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[(chunk >>> 12) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[(chunk >>> 6) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[chunk & 0x3F]);
			i+=3;
		}
		int rem=input.length-i;
		if(rem==1){
			int chunk=input[i] & 0xFF;
			out.append(BASE64_URL_ALPHABET[(chunk >>> 2) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[(chunk << 4) & 0x3F]);
		}else if(rem==2){
			int chunk=((input[i] & 0xFF) << 8) | (input[i+1] & 0xFF);
			out.append(BASE64_URL_ALPHABET[(chunk >>> 10) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[(chunk >>> 4) & 0x3F]);
			out.append(BASE64_URL_ALPHABET[(chunk << 2) & 0x3F]);
		}
		return out.toString();
	}
}
