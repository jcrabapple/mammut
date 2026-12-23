package org.joinmastodon.android.api.requests.oauth;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Token;

public class GetOauthToken extends MastodonAPIRequest<Token>{
	public GetOauthToken(String clientID, String clientSecret, String code, GrantType grantType, @Nullable String codeVerifier){
		super(HttpMethod.POST, "/oauth/token", Token.class);
		setRequestBody(new Request(clientID, clientSecret, code, grantType,
				grantType==GrantType.CLIENT_CREDENTIALS ? AccountSessionManager.SCOPE : null,
				grantType==GrantType.CLIENT_CREDENTIALS ? null : AccountSessionManager.REDIRECT_URI,
				grantType==GrantType.AUTHORIZATION_CODE ? codeVerifier : null));
	}

	@Override
	protected String getPathPrefix(){
		return "";
	}

	/*package*/ static class Request{
		public GrantType grantType;
		public String clientId;
		public String clientSecret;
		public String redirectUri;
		public String scope;
		public String code;
		public String codeVerifier;

		public Request(String clientId, String clientSecret, String code, GrantType grantType, String scope, String redirectUri, @Nullable String codeVerifier){
			this.clientId=clientId;
			this.clientSecret=clientSecret;
			this.code=code;
			this.grantType=grantType;
			this.scope=scope;
			this.redirectUri=redirectUri;
			this.codeVerifier=codeVerifier;
		}
	}

	public enum GrantType{
		@SerializedName("authorization_code")
		AUTHORIZATION_CODE,
		@SerializedName("client_credentials")
		CLIENT_CREDENTIALS
	}
}
