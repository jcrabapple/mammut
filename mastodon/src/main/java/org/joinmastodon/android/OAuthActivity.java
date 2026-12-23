package org.joinmastodon.android;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Toast;

import org.joinmastodon.android.api.requests.accounts.GetOwnAccount;
import org.joinmastodon.android.api.requests.oauth.GetOauthToken;
import org.joinmastodon.android.api.requests.oauth.OAuthAuthorizeUrl;
import org.joinmastodon.android.api.session.AccountActivationInfo;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Application;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.Token;
import org.joinmastodon.android.ui.utils.UiUtils;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class OAuthActivity extends Activity{
	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState){
		UiUtils.setUserPreferredTheme(this);
		super.onCreate(savedInstanceState);
		Uri uri=getIntent().getData();
		if(uri==null || isTaskRoot() || !isExpectedCallbackUri(uri)){
			finish();
			return;
		}
		AccountSessionManager sessionManager=AccountSessionManager.getInstance();
		if(!OAuthAuthorizeUrl.isStateValid(sessionManager.getAuthenticatingState(), uri.getQueryParameter("state"))){
			finish();
			return;
		}
		if(uri.getQueryParameter("error")!=null){
			sessionManager.clearAuthenticatingSession();
			String error=uri.getQueryParameter("error_description");
			if(TextUtils.isEmpty(error))
				error=uri.getQueryParameter("error");
			Toast.makeText(this, error, Toast.LENGTH_LONG).show();
			finish();
			restartMainActivity();
			return;
		}
		String code=uri.getQueryParameter("code");
		if(TextUtils.isEmpty(code)){
			sessionManager.clearAuthenticatingSession();
			finish();
			return;
		}
		Instance instance=sessionManager.getAuthenticatingInstance();
		Application app=sessionManager.getAuthenticatingApp();
		boolean isSignup=sessionManager.isAuthenticatingForSignup();
		String codeVerifier=sessionManager.getAuthenticatingCodeVerifier();
		sessionManager.clearAuthenticatingSession();
		if(instance==null || app==null || TextUtils.isEmpty(codeVerifier)){
			finish();
			return;
		}
		ProgressDialog progress=new ProgressDialog(this);
		progress.setMessage(getString(R.string.finishing_auth));
		progress.setCancelable(false);
		progress.show();
		boolean allowNonfunctional=isSignup || instance.supportsOAuthSignup();
		new GetOauthToken(app.clientId, app.clientSecret, code, GetOauthToken.GrantType.AUTHORIZATION_CODE, codeVerifier)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Token token){
						new GetOwnAccount(allowNonfunctional)
								.setCallback(new Callback<>(){
									@Override
									public void onSuccess(Account account){
										if(!account.isFunctional()){
											if(account.state!=null && account.state.isPendingActivation()){
												AccountActivationInfo activationInfo=AccountActivationInfo.fromOAuthAccountState(account.state, System.currentTimeMillis());
												AccountSessionManager.getInstance().addAccount(instance, token, account, app, activationInfo);
												progress.dismiss();
												finish();
												Intent intent=new Intent(OAuthActivity.this, MainActivity.class);
												intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
												startActivity(intent);
												return;
											}
											String msg=account.state!=null && !TextUtils.isEmpty(account.state.error)
													? account.state.error
													: getString(R.string.account_not_functional_error);
											Toast.makeText(OAuthActivity.this, msg, Toast.LENGTH_LONG).show();
											progress.dismiss();
											finish();
											restartMainActivity();
											return;
										}
										AccountSessionManager.getInstance().addAccount(instance, token, account, app, null);
										progress.dismiss();
										finish();
										// not calling restartMainActivity() here on purpose to have it recreated (notice different flags)
										Intent intent=new Intent(OAuthActivity.this, MainActivity.class);
										intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
										startActivity(intent);
									}

									@Override
									public void onError(ErrorResponse error){
										handleError(error);
										progress.dismiss();
									}
								})
								.exec(instance.getDomain(), token);
					}

					@Override
					public void onError(ErrorResponse error){
						handleError(error);
						progress.dismiss();
					}
				})
				.execNoAuth(instance.getDomain());
	}

	private static boolean isExpectedCallbackUri(Uri uri){
		Uri expected=Uri.parse(AccountSessionManager.REDIRECT_URI);
		return expected.getScheme()!=null && expected.getScheme().equals(uri.getScheme())
				&& expected.getHost()!=null && expected.getHost().equals(uri.getHost());
	}

	private void handleError(ErrorResponse error){
		error.showToast(OAuthActivity.this);
		finish();
		restartMainActivity();
	}

	private void restartMainActivity(){
		Intent intent=new Intent(this, MainActivity.class);
		intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
		startActivity(intent);
	}
}
