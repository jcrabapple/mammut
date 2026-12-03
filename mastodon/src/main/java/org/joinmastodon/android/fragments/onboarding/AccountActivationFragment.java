package org.joinmastodon.android.fragments.onboarding;

import android.annotation.SuppressLint;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import org.joinmastodon.android.MainActivity;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.accounts.GetOwnAccount;
import org.joinmastodon.android.api.requests.accounts.ResendConfirmationEmail;
import org.joinmastodon.android.api.requests.accounts.UpdateAccountCredentials;
import org.joinmastodon.android.api.session.AccountActivationInfo;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.fragments.settings.SettingsMainFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.ui.sheets.AccountSwitcherSheet;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.io.File;
import java.util.Collections;

import androidx.annotation.Nullable;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.fragments.ToolbarFragment;

public class AccountActivationFragment extends ToolbarFragment{
	private String accountID;

	private Button openEmailBtn, resendBtn;
	private View contentView, resendRow;
	private TextView subtitleView;
	private Handler uiHandler=new Handler(Looper.getMainLooper());
	private Runnable pollRunnable=this::tryGetAccount;
	private APIRequest currentRequest;
	private Runnable resendTimer=this::updateResendTimer;
	private long lastResendTime;
	private boolean visible;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		accountID=getArguments().getString("account");
		setTitle(R.string.confirm_email_title);
		AccountSession session=AccountSessionManager.getInstance().getAccount(accountID);
		lastResendTime=session.activationInfo!=null ? session.activationInfo.lastEmailConfirmationResend : 0;
	}

	@Nullable
	@Override
	public View onCreateContentView(LayoutInflater inflater, @Nullable ViewGroup container, Bundle savedInstanceState){
		View view=inflater.inflate(R.layout.fragment_onboarding_activation, container, false);

		openEmailBtn=view.findViewById(R.id.btn_next);
		openEmailBtn.setOnClickListener(this::onOpenEmailClick);
		openEmailBtn.setOnLongClickListener(v->{
			Bundle args=new Bundle();
			args.putString("account", accountID);
			Nav.go(getActivity(), SettingsMainFragment.class, args);
			return true;
		});
		resendRow=view.findViewById(R.id.resend_row);
		resendBtn=view.findViewById(R.id.btn_resend);
		resendBtn.setOnClickListener(this::onResendClick);
		subtitleView=view.findViewById(R.id.subtitle);
		AccountSession session=AccountSessionManager.getInstance().getAccount(accountID);
		updateActivationUi(session);
		updateResendTimer();

		contentView=view;
		return view;
	}

	private void updateActivationUi(AccountSession session){
		if(subtitleView==null || session==null)
			return;
		AccountActivationInfo info=session.activationInfo;
		boolean approvalOnly=info!=null && info.isPendingApprovalOnly();
		setTitle(approvalOnly ? R.string.pending_approval_title : R.string.confirm_email_title);
		if(info!=null && !TextUtils.isEmpty(info.stateError)){
			subtitleView.setText(info.stateError);
		}else if(approvalOnly){
			subtitleView.setText(getString(R.string.pending_approval_subtitle, session.domain));
		}else if(info!=null && !TextUtils.isEmpty(info.email) && !"?".equals(info.email)){
			subtitleView.setText(getString(R.string.confirm_email_subtitle, info.email));
		}else{
			subtitleView.setText(getString(R.string.confirm_email_subtitle_generic, session.domain));
		}
		if(resendRow!=null)
			resendRow.setVisibility(approvalOnly ? View.GONE : View.VISIBLE);
		if(openEmailBtn!=null)
			openEmailBtn.setVisibility(approvalOnly ? View.GONE : View.VISIBLE);
	}

	@Override
	public boolean wantsLightStatusBar(){
		return !UiUtils.isDarkTheme();
	}

	@Override
	protected void onUpdateToolbar(){
		super.onUpdateToolbar();
		getToolbar().setBackground(null);
		getToolbar().setElevation(0);
	}

	@Override
	protected boolean canGoBack(){
		return true;
	}

	@Override
	public void onToolbarNavigationClick(){
		new AccountSwitcherSheet(getActivity(), null).show();
	}

	@Override
	public void onApplyWindowInsets(WindowInsets insets){
		super.onApplyWindowInsets(UiUtils.applyBottomInsetToFixedView(contentView, insets));
	}

	@Override
	protected void onShown(){
		super.onShown();
		visible=true;
		tryGetAccount();
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		visible=false;
		if(currentRequest!=null){
			currentRequest.cancel();
			currentRequest=null;
		}else{
			uiHandler.removeCallbacks(pollRunnable);
		}
	}

	private void onOpenEmailClick(View v){
		try{
			startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		}catch(ActivityNotFoundException|IllegalArgumentException x){
			Toast.makeText(getActivity(), R.string.no_app_to_handle_action, Toast.LENGTH_SHORT).show();
		}
	}

	private void onResendClick(View v){
		new ResendConfirmationEmail(null)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Object result){
						Toast.makeText(getActivity(), R.string.resent_email, Toast.LENGTH_SHORT).show();
						AccountSession session=AccountSessionManager.getInstance().getAccount(accountID);
						if(session.activationInfo==null){
							session.activationInfo=new AccountActivationInfo("?", System.currentTimeMillis());
						}else{
							session.activationInfo.lastEmailConfirmationResend=System.currentTimeMillis();
						}
						lastResendTime=session.activationInfo.lastEmailConfirmationResend;
						AccountSessionManager.getInstance().writeAccountActivationInfo(accountID);
						updateResendTimer();
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(getActivity());
					}
				})
				.wrapProgress(getActivity(), R.string.loading, false)
				.exec(accountID);
	}

	private void tryGetAccount(){
		if(AccountSessionManager.getInstance().tryGetAccount(accountID)==null){
			uiHandler.removeCallbacks(pollRunnable);
			((MainActivity)getActivity()).restartHomeFragment();
			return;
		}
		currentRequest=new GetOwnAccount(true)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Account result){
						currentRequest=null;
						AccountSessionManager mgr=AccountSessionManager.getInstance();
						AccountSession session=mgr.tryGetAccount(accountID);
						if(session==null)
							return;
						// MAMMUT: Mastodon 5.0 allow_nonfunctional=true returns HTTP 200 with
						// Account.State while email confirmation or moderator approval is pending.
						if(!result.isFunctional()){
							if(session.activationInfo==null)
								session.activationInfo=AccountActivationInfo.fromOAuthAccountState(result.state, System.currentTimeMillis());
							else
								session.activationInfo.applyAccountState(result.state);
							mgr.writeAccountActivationInfo(accountID);
							if(getActivity()!=null)
								updateActivationUi(session);
							if(result.state!=null && result.state.isPendingActivation()){
								uiHandler.postDelayed(pollRunnable, 10_000L);
							}else if(getActivity()!=null && result.state!=null && !TextUtils.isEmpty(result.state.error)){
								Toast.makeText(getActivity(), result.state.error, Toast.LENGTH_LONG).show();
							}
							return;
						}
						boolean wasOAuthSignup=session.activationInfo!=null && session.activationInfo.oauthSignup;
						Instance instance=mgr.getInstanceInfo(session.domain);
						mgr.removeAccount(accountID);
						mgr.addAccount(instance, session.token, result, session.app, null);
						String newID=mgr.getLastActiveAccountID();
						accountID=newID;
						if(!wasOAuthSignup && (session.self.avatar!=null || session.self.displayName!=null) && !getArguments().getBoolean("debug")){
							new UpdateAccountCredentials(session.self.displayName, "", (File)null, null, Collections.emptyList())
									.setCallback(new Callback<>(){
										@Override
										public void onSuccess(Account result){
											mgr.updateAccountInfo(newID, result);
											proceed();
										}

										@Override
										public void onError(ErrorResponse error){
											proceed();
										}
									})
									.exec(newID);
						}else{
							proceed();
						}
					}

					@Override
					public void onError(ErrorResponse error){
						currentRequest=null;
						uiHandler.postDelayed(pollRunnable, 10_000L);
					}
				})
				.exec(accountID);
	}

	@SuppressLint("DefaultLocale")
	private void updateResendTimer(){
		long sinceResend=System.currentTimeMillis()-lastResendTime;
		if(sinceResend>59_000L){
			resendBtn.setText(R.string.resend);
			resendBtn.setEnabled(true);
			return;
		}
		int seconds=(int)((60_000L-sinceResend)/1000L);
		resendBtn.setText(String.format("%s (%d)", getString(R.string.resend), seconds));
		if(resendBtn.isEnabled())
			resendBtn.setEnabled(false);
		resendBtn.postDelayed(resendTimer, 500);
	}

	@Override
	public void onDestroyView(){
		super.onDestroyView();
		resendBtn.removeCallbacks(resendTimer);
	}

	private void proceed(){
		if(!visible)
			return;
		Bundle args=new Bundle();
		args.putString("account", accountID);
//		Nav.goClearingStack(getActivity(), HomeFragment.class, args);
		Nav.goClearingStack(getActivity(), OnboardingFollowSuggestionsFragment.class, args);
	}
}
