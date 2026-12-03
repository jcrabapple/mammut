package org.joinmastodon.android.api.session;

import androidx.annotation.Nullable;

import com.google.gson.annotations.SerializedName;

import org.joinmastodon.android.model.Account;

public class AccountActivationInfo{
	@SerializedName(value="email", alternate="a")
	public String email;
	@SerializedName(value="last_email_confirmation_resend", alternate="b")
	public long lastEmailConfirmationResend;
	@SerializedName("oauth_signup")
	public boolean oauthSignup;
	@SerializedName("state_error_code")
	@Nullable
	public String stateErrorCode;
	@SerializedName("state_error")
	@Nullable
	public String stateError;
	@SerializedName("email_confirmed")
	public boolean emailConfirmed;

	public AccountActivationInfo(String email, long lastEmailConfirmationResend){
		this.email=email;
		this.lastEmailConfirmationResend=lastEmailConfirmationResend;
	}

	public static AccountActivationInfo fromOAuthAccountState(@Nullable Account.State state, long timestampMs){
		AccountActivationInfo info=new AccountActivationInfo("", timestampMs);
		info.oauthSignup=true;
		info.applyAccountState(state);
		return info;
	}

	public void applyAccountState(@Nullable Account.State state){
		if(state==null)
			return;
		this.stateErrorCode=state.errorCode;
		this.stateError=state.error;
		this.emailConfirmed=state.confirmed;
	}

	public boolean isPendingApprovalOnly(){
		if("pending_approval".equals(stateErrorCode))
			return true;
		return oauthSignup && emailConfirmed;
	}
}
