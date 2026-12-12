package org.joinmastodon.android;

import android.Manifest;
import android.app.Application;
import android.app.Fragment;
import android.app.assist.AssistContent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.BadParcelableException;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.api.ObjectValidationException;
import org.joinmastodon.android.api.requests.search.GetSearchResults;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.fragments.AssistContentProviderFragment;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.fragments.HomeFragment;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.fragments.SplashFragment;
import org.joinmastodon.android.fragments.ThreadFragment;
import org.joinmastodon.android.fragments.onboarding.AccountActivationFragment;
import org.joinmastodon.android.fragments.onboarding.CustomWelcomeFragment;
import org.joinmastodon.android.model.Notification;
import org.joinmastodon.android.model.SearchResults;
import org.joinmastodon.android.ui.UpdateDialogController;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.updater.GithubSelfUpdater;
import org.joinmastodon.android.updater.UpdatePromptPolicy;
import org.parceler.Parcels;

import java.lang.reflect.InvocationTargetException;

import androidx.annotation.Nullable;
import me.grishka.appkit.FragmentStackActivity;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class MainActivity extends FragmentStackActivity{
	private static final String TAG="MainActivity";
	private static final String EXTRA_SHOW_UPDATE_DIALOG="show_update_dialog";
	private static String lastAutoPromptedVersion;
	private boolean isResumedForUpdatePrompt;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState){
		AccountSession session=getCurrentSession();
		UiUtils.setUserPreferredTheme(this, /* MOSHIDON: this is for per account user themes */ session);
		super.onCreate(savedInstanceState);

		if(savedInstanceState==null){
			restartHomeFragment();
		}else{
			handleNotificationHandoff(getIntent());
		}

		if(BuildConfig.BUILD_TYPE.startsWith("appcenter")){
			// Call the appcenter SDK wrapper through reflection because it is only present in beta builds
			try{
				Class.forName("org.joinmastodon.android.AppCenterWrapper").getMethod("init", Application.class).invoke(null, getApplication());
			}catch(ClassNotFoundException|NoSuchMethodException|IllegalAccessException|InvocationTargetException ignore){}
		}else if(GithubSelfUpdater.needSelfUpdating()){
			GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
			if(updater!=null)
				updater.maybeCheckForUpdates();
		}
		handleUpdateDialogIntent(getIntent());
		E.register(this);
	}

	@Override
	protected void onDestroy(){
		E.unregister(this);
		super.onDestroy();
	}

	@Override
	protected void onResume(){
		super.onResume();
		isResumedForUpdatePrompt=true;
		if(GithubSelfUpdater.needSelfUpdating()){
			GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
			if(updater!=null){
				if(updater.isPendingInstallAfterPermission()){
					if(Build.VERSION.SDK_INT<Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls()){
						updater.installUpdate(this);
						return;
					}else{
						updater.setPendingInstallAfterPermission(false);
					}
				}
				updater.maybeCheckForUpdates();
				maybeShowUpdatePrompt();
			}
		}
	}

	@Override
	protected void onPause(){
		isResumedForUpdatePrompt=false;
		super.onPause();
	}

	@Subscribe
	public void onSelfUpdateStateChanged(SelfUpdateStateChangedEvent ev){
		if(isResumedForUpdatePrompt && !isFinishing() && !isDestroyed()){
			maybeShowUpdatePrompt();
		}
	}

	private void maybeShowUpdatePrompt(){
		if(!GithubSelfUpdater.needSelfUpdating())
			return;
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		if(updater==null)
			return;
		GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
		String version=info!=null ? info.version : null;
		if(UpdatePromptPolicy.shouldAutoPrompt(updater.getState(), version, updater.getDismissedVersion(), lastAutoPromptedVersion)){
			lastAutoPromptedVersion=version;
			UpdateDialogController.show(this);
		}
	}

	private boolean handleUpdateDialogIntent(@Nullable Intent intent){
		if(intent==null || !intent.getBooleanExtra(EXTRA_SHOW_UPDATE_DIALOG, false))
			return false;
		intent.removeExtra(EXTRA_SHOW_UPDATE_DIALOG);
		if(GithubSelfUpdater.needSelfUpdating()){
			GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
			if(updater!=null && updater.getUpdateInfo()!=null){
				UpdateDialogController.show(this);
			}else if(updater!=null){
				updater.checkForUpdatesNow((result, info, err)->{
					if(result==GithubSelfUpdater.CheckResult.UPDATE_AVAILABLE && !isFinishing() && !isDestroyed())
						UpdateDialogController.show(this);
				});
			}
		}
		return true;
	}

	@Override
	protected void onNewIntent(Intent intent){
		super.onNewIntent(intent);
		setIntent(intent);
		if(handleUpdateDialogIntent(intent)){
			return;
		}
		if(handleNotificationHandoff(intent)){
			return;
		}
		if(intent.getBooleanExtra("compose", false)){
			showCompose();
		}else if(Intent.ACTION_VIEW.equals(intent.getAction())){
			handleURL(intent.getData(), null);
		}else if(intent.getBooleanExtra("explore", false)){
			restartHomeFragment();
		}/*else if(intent.hasExtra(PackageInstaller.EXTRA_STATUS) && GithubSelfUpdater.needSelfUpdating()){
			GithubSelfUpdater.getInstance().handleIntentFromInstaller(intent, this);
		}*/
	}

	private boolean handleNotificationHandoff(@Nullable Intent intent){
		if(intent==null)
			return false;
		NotificationHandoff.Entry handoff=NotificationHandoff.take(intent.getStringExtra(EXTRA_NOTIFICATION_HANDOFF));
		intent.removeExtra(EXTRA_NOTIFICATION_HANDOFF);
		if(handoff==null)
			return false;
		String accountID=handoff.accountID;
		try{
			AccountSessionManager.getInstance().getAccount(accountID);
		}catch(IllegalStateException x){
			return true;
		}
		if(handoff.notification!=null && showFragmentForNotification(handoff.notification, accountID)){
			return true;
		}
		openNotificationsTab(accountID);
		return true;
	}

	private void openNotificationsTab(String accountID){
		AccountSessionManager.getInstance().setLastActiveAccountID(accountID);
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putString("tab", "notifications");
		Fragment fragment=new HomeFragment();
		fragment.setArguments(args);
		showFragmentClearingBackStack(fragment);
	}

	public void handleURL(Uri uri, String accountID){
		if(uri==null)
			return;
		if(!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme()))
			return;
		AccountSession session;
		if(accountID==null)
			session=AccountSessionManager.getInstance().getLastActiveAccount();
		else
			session=AccountSessionManager.get(accountID);
		if(session==null || !session.activated)
			return;
		openSearchQuery(uri.toString(), session.getID(), R.string.opening_link, false, null);
	}

	public void openSearchQuery(String q, String accountID, int progressText, boolean fromSearch, GetSearchResults.Type type){
		new GetSearchResults(q, type, true, null, 0, 0)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(SearchResults result){
						Bundle args=new Bundle();
						args.putString("account", accountID);
						if(result.statuses!=null && !result.statuses.isEmpty()){
							args.putParcelable("status", Parcels.wrap(result.statuses.get(0)));
							Nav.go(MainActivity.this, ThreadFragment.class, args);
						}else if(result.accounts!=null && !result.accounts.isEmpty()){
							args.putParcelable("profileAccount", Parcels.wrap(result.accounts.get(0)));
							Nav.go(MainActivity.this, ProfileFragment.class, args);
						}else{
							Toast.makeText(MainActivity.this, fromSearch ? R.string.no_search_results : R.string.link_not_supported, Toast.LENGTH_SHORT).show();
						}
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(MainActivity.this);
					}
				})
				.wrapProgress(this, progressText, true)
				.exec(accountID);
	}

	/**
	 * MAMMUT: Pure check for whether a tapped notification can be opened directly into a
	 * {@link ThreadFragment} (status) or {@link ProfileFragment} (account), versus falling back
	 * to the Notifications tab.
	 */
	public static boolean canOpenNotification(@Nullable Notification notification){
		if(notification==null)
			return false;
		try{
			notification.postprocess();
		}catch(ObjectValidationException x){
			return false;
		}
		return notification.status!=null || notification.account!=null;
	}

	private boolean showFragmentForNotification(Notification notification, String accountID){
		if(!canOpenNotification(notification))
			return false;
		Fragment fragment;
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putBoolean("_can_go_back", true);
		if(notification.status!=null){
			fragment=new ThreadFragment();
			args.putParcelable("status", Parcels.wrap(notification.status));
		}else if(notification.account!=null){
			fragment=new ProfileFragment();
			args.putParcelable("profileAccount", Parcels.wrap(notification.account));
		}else{
			return false;
		}
		fragment.setArguments(args);
		showFragment(fragment);
		Intent intent=getIntent();
		intent.removeExtra(EXTRA_NOTIFICATION_HANDOFF);
		setIntent(intent);
		return true;
	}

	private void showCompose(){
		AccountSession session=AccountSessionManager.getInstance().getLastActiveAccount();
		if(session==null || !session.activated)
			return;
		ComposeFragment compose=new ComposeFragment();
		Bundle composeArgs=new Bundle();
		composeArgs.putString("account", session.getID());
		compose.setArguments(composeArgs);
		showFragment(compose);
	}

	private void maybeRequestNotificationsPermission(){
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.TIRAMISU && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
			requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
		}
	}

	// MOSHIDON: we use this
	public void restartActivity(){
		finish();
		startActivity(new Intent(this, MainActivity.class));
	}

	public void restartHomeFragment(){
		if(AccountSessionManager.getInstance().getLoggedInAccounts().isEmpty()){
			showFragmentClearingBackStack(new CustomWelcomeFragment());
		}else{
			AccountSessionManager.getInstance().maybeUpdateLocalInfo();
			AccountSession session;
			Bundle args=new Bundle();
			Intent intent=getIntent();
			NotificationHandoff.Entry handoff=NotificationHandoff.take(intent.getStringExtra(EXTRA_NOTIFICATION_HANDOFF));
			intent.removeExtra(EXTRA_NOTIFICATION_HANDOFF);
			boolean openNotificationDirectly=handoff!=null && canOpenNotification(handoff.notification);
			if(handoff!=null){
				try{
					session=AccountSessionManager.getInstance().getAccount(handoff.accountID);
					if(!openNotificationDirectly)
						args.putString("tab", "notifications");
				}catch(IllegalStateException x){
					session=AccountSessionManager.getInstance().getLastActiveAccount();
				}
			}else{
				session=AccountSessionManager.getInstance().getLastActiveAccount();
			}
			args.putString("account", session.getID());
			Fragment fragment=session.activated ? new HomeFragment() : new AccountActivationFragment();
			fragment.setArguments(args);
			showFragmentClearingBackStack(fragment);
			if(openNotificationDirectly){
				showFragmentForNotification(handoff.notification, session.getID());
			}else if(intent.getBooleanExtra("compose", false)){
				showCompose();
			}else if(intent.getBooleanExtra("explore", false) && fragment instanceof HomeFragment hf){
				// MAMMUT: search moved out of the tab bar; the explore intent opens Discover
				getWindow().getDecorView().post(()->org.joinmastodon.android.ui.utils.NavToolbarUtils.openDiscover(this, hf.getAccountID()));
			}else if(Intent.ACTION_VIEW.equals(intent.getAction())){
				handleURL(intent.getData(), null);
			}else{
				maybeRequestNotificationsPermission();
			}
		}
	}

	// MOSHIDON:
	public AccountSession getCurrentSession(){
		Intent intent=getIntent();
		NotificationHandoff.Entry handoff=NotificationHandoff.peek(intent!=null ? intent.getStringExtra(EXTRA_NOTIFICATION_HANDOFF) : null);
		if(handoff!=null){
			try{
				return AccountSessionManager.getInstance().getAccount(handoff.accountID);
			}catch(IllegalStateException ignored){
				return AccountSessionManager.getInstance().getLastActiveAccount();
			}
		}
		return AccountSessionManager.getInstance().getLastActiveAccount();
	}

	public static final String EXTRA_NOTIFICATION_HANDOFF="notificationHandoffToken";

	/**
	 * MAMMUT: Wave 2 S-M6 — in-process one-shot handoff between unexported
	 * {@link NotificationTapActivity} and exported {@link MainActivity}, preventing
	 * external apps from forging notification Parcelables or crashing onNewIntent/onCreate.
	 */
	public static final class NotificationHandoff{
		public static final class Entry{
			public final String accountID;
			@Nullable
			public final Notification notification;

			Entry(String accountID, @Nullable Notification notification){
				this.accountID=accountID;
				this.notification=notification;
			}
		}

		private static final java.util.concurrent.ConcurrentHashMap<String, Entry> PENDING=new java.util.concurrent.ConcurrentHashMap<>();

		private NotificationHandoff(){}

		public static String put(String accountID, @Nullable Notification notification){
			if(PENDING.size()>32)
				PENDING.clear();
			String token=java.util.UUID.randomUUID().toString();
			PENDING.put(token, new Entry(accountID, notification));
			return token;
		}

		@Nullable
		public static Entry peek(@Nullable String token){
			return token==null ? null : PENDING.get(token);
		}

		@Nullable
		public static Entry take(@Nullable String token){
			return token==null ? null : PENDING.remove(token);
		}
	}

	public Fragment getTopmostFragment(){
		if(fragmentContainers.isEmpty())
			return null;
		return getFragmentManager().findFragmentById(fragmentContainers.get(fragmentContainers.size()-1).getId());
	}

	/**
	 * MAMMUT: pops any fragments stacked above {@link HomeFragment} and switches its destination.
	 * Uses {@code fragmentContainers} + {@code findFragmentById} so it works on API 23+ without
	 * relying on API 26's {@code FragmentManager.getFragments()} or touching a detached fragment.
	 */
	public void navigateToHomeDestination(org.joinmastodon.android.ui.NavDestination destination){
		android.app.FragmentManager fm=getFragmentManager();
		HomeFragment home=null;
		int homeIndex=-1;
		for(int i=fragmentContainers.size()-1;i>=0;i--){
			Fragment f=fm.findFragmentById(fragmentContainers.get(i).getId());
			if(f instanceof HomeFragment hf){
				home=hf;
				homeIndex=i;
				break;
			}
		}
		if(home==null)
			return;
		for(int i=fragmentContainers.size()-1;i>homeIndex;i--){
			Fragment top=fm.findFragmentById(fragmentContainers.get(i).getId());
			if(top!=null)
				removeFragment(top, i==fragmentContainers.size()-1);
		}
		home.setDestination(destination);
	}

	@Override
	public void onProvideAssistContent(AssistContent outContent){
		if(getTopmostFragment() instanceof AssistContentProviderFragment provider){
			provider.onProvideAssistContent(outContent);
		}
	}

	// MAMMUT: ported from upstream master — enlarge all text when enabled
	@Override
	protected void attachBaseContext(Context base){
		if(!GlobalUserPreferences.enhanceTextSize){
			super.attachBaseContext(base);
			return;
		}

		Configuration override=new Configuration(base.getResources().getConfiguration());
		// This is the font multiplier, which should be multiplied by, because the system settings also play a role here
		override.fontScale*=1.15f;
		Context newBase=base.createConfigurationContext(override);

		super.attachBaseContext(newBase);
	}
}
