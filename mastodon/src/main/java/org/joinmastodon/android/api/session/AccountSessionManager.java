package org.joinmastodon.android.api.session;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.E;
import org.joinmastodon.android.MainActivity;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.CacheController;
import org.joinmastodon.android.api.DatabaseRunnable;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.api.PushSubscriptionManager;
import org.joinmastodon.android.api.WrapperRequest;
import org.joinmastodon.android.api.gson.JsonObjectBuilder;
import org.joinmastodon.android.api.requests.accounts.GetOwnAccount;
import org.joinmastodon.android.api.requests.filters.GetLegacyFilters;
import org.joinmastodon.android.api.requests.instance.GetCustomEmojis;
import org.joinmastodon.android.api.requests.instance.GetInstanceV1;
import org.joinmastodon.android.api.requests.instance.GetInstanceV2;
import org.joinmastodon.android.api.requests.oauth.CreateOAuthApp;
import org.joinmastodon.android.api.requests.oauth.OAuthAuthorizeUrl;
import org.joinmastodon.android.events.AccountLoggedOutEvent;
import org.joinmastodon.android.events.EmojiUpdatedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Application;
import org.joinmastodon.android.model.Emoji;
import org.joinmastodon.android.model.EmojiCategory;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.InstanceV1;
import org.joinmastodon.android.model.InstanceV2;
import org.joinmastodon.android.model.LegacyFilter;
import org.joinmastodon.android.model.Preferences;
import org.joinmastodon.android.model.Token;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.utils.UnifiedPushHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.browser.customtabs.CustomTabsIntent;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class AccountSessionManager{
	private static final String TAG="AccountSessionManager";
	public static final String SCOPE="read write follow push";
	public static final String REDIRECT_URI=getRedirectURI();
	private static final int DB_VERSION=3;

	public enum EmojiLoadState{
		UNLOADED,
		LOADING,
		LOADED
	}

	/*package*/ static final class CustomEmojiLoader{
		static final String READ_INSTANCE_INFO_SQL=
				"SELECT domain, instance_obj, last_updated, version FROM instances WHERE `domain` = ?";
		static final int INSTANCE_QUERY_BATCH_SIZE=500;
		private static final String READ_INSTANCES_INFO_SQL_PREFIX=
				"SELECT domain, instance_obj, last_updated, version FROM instances WHERE `domain` IN (";

		static String normalizeDomain(String domain){
			return domain==null ? "" : domain.toLowerCase(Locale.US);
		}

		static List<List<String>> partitionNormalizedDomains(@Nullable Collection<String> domains, int batchSize){
			if(batchSize<=0)
				throw new IllegalArgumentException("batchSize must be positive: "+batchSize);
			if(domains==null || domains.isEmpty())
				return Collections.emptyList();
			LinkedHashSet<String> unique=new LinkedHashSet<>();
			for(String rawDomain : domains){
				String normalized=normalizeDomain(rawDomain);
				if(!normalized.isEmpty()){
					unique.add(normalized);
				}
			}
			if(unique.isEmpty())
				return Collections.emptyList();
			List<String> ordered=new ArrayList<>(unique);
			List<List<String>> batches=new ArrayList<>((ordered.size()+batchSize-1)/batchSize);
			for(int start=0; start<ordered.size(); start+=batchSize){
				int end=Math.min(start+batchSize, ordered.size());
				batches.add(new ArrayList<>(ordered.subList(start, end)));
			}
			return batches;
		}

		static String buildBatchedInstanceInfoSql(int domainCount){
			if(domainCount<=0)
				throw new IllegalArgumentException("domainCount must be positive: "+domainCount);
			StringBuilder sb=new StringBuilder(READ_INSTANCES_INFO_SQL_PREFIX.length()+domainCount*3);
			sb.append(READ_INSTANCES_INFO_SQL_PREFIX);
			for(int i=0; i<domainCount; i++){
				if(i>0)
					sb.append(", ");
				sb.append('?');
			}
			sb.append(')');
			return sb.toString();
		}

		static Instance parseInstance(Gson gson, String instanceJson, int version){
			return gson.fromJson(instanceJson, switch(version){
				case 1 -> InstanceV1.class;
				case 2 -> InstanceV2.class;
				default -> throw new IllegalStateException("Unexpected value: "+version);
			});
		}

		static boolean tryBeginEmojiLoad(String domain, ConcurrentHashMap<String, EmojiLoadState> states){
			String key=normalizeDomain(domain);
			if(key.isEmpty())
				return false;
			synchronized(states){
				EmojiLoadState prev=states.get(key);
				if(prev!=null && prev!=EmojiLoadState.UNLOADED)
					return false;
				states.put(key, EmojiLoadState.LOADING);
				return true;
			}
		}

		static boolean completeDiskEmojiLoad(
				String domain,
				@Nullable List<Emoji> parsedEmojis,
				@Nullable Long lastUpdated,
				ConcurrentHashMap<String, List<EmojiCategory>> customEmojisMap,
				ConcurrentHashMap<String, EmojiLoadState> states,
				ConcurrentHashMap<String, Long> lastUpdatedMap,
				Consumer<String> mainThreadEventPoster){
			String key=normalizeDomain(domain);
			if(key.isEmpty())
				return false;
			List<EmojiCategory> grouped=parsedEmojis!=null ? groupCustomEmojis(parsedEmojis) : null;
			synchronized(states){
				if(states.get(key)!=EmojiLoadState.LOADING)
					return false;
				if(grouped!=null){
					customEmojisMap.put(key, grouped);
					if(lastUpdated!=null && lastUpdated>0){
						lastUpdatedMap.put(key, lastUpdated);
					}
				}else{
					lastUpdatedMap.remove(key);
				}
				states.put(key, EmojiLoadState.LOADED);
			}
			if(mainThreadEventPoster!=null){
				mainThreadEventPoster.accept(key);
			}
			return true;
		}

		static void completeNetworkEmojiLoad(
				String domain,
				@Nullable List<Emoji> emojis,
				long lastUpdated,
				ConcurrentHashMap<String, List<EmojiCategory>> customEmojisMap,
				ConcurrentHashMap<String, EmojiLoadState> states,
				ConcurrentHashMap<String, Long> lastUpdatedMap){
			String key=normalizeDomain(domain);
			if(key.isEmpty())
				return;
			List<EmojiCategory> grouped=groupCustomEmojis(emojis);
			synchronized(states){
				customEmojisMap.put(key, grouped);
				lastUpdatedMap.put(key, lastUpdated);
				states.put(key, EmojiLoadState.LOADED);
			}
		}

		static void removeDomain(
				String domain,
				ConcurrentHashMap<String, List<EmojiCategory>> customEmojisMap,
				ConcurrentHashMap<String, EmojiLoadState> states,
				ConcurrentHashMap<String, Long> lastUpdatedMap){
			String key=normalizeDomain(domain);
			if(key.isEmpty())
				return;
			synchronized(states){
				customEmojisMap.remove(key);
				lastUpdatedMap.remove(key);
				states.remove(key);
			}
		}

		static void clear(
				ConcurrentHashMap<String, List<EmojiCategory>> customEmojisMap,
				ConcurrentHashMap<String, EmojiLoadState> states,
				ConcurrentHashMap<String, Long> lastUpdatedMap){
			synchronized(states){
				customEmojisMap.clear();
				lastUpdatedMap.clear();
				states.clear();
			}
		}

		static List<EmojiCategory> groupCustomEmojis(@Nullable List<Emoji> emojis){
			if(emojis==null || emojis.isEmpty())
				return Collections.emptyList();
			return emojis.stream()
					.filter(e->e!=null && e.visibleInPicker)
					.collect(Collectors.groupingBy(e->e.category==null ? "" : e.category))
					.entrySet()
					.stream()
					.map(e->new EmojiCategory(e.getKey(), e.getValue()))
					.sorted(Comparator.comparing(c->c.title))
					.collect(Collectors.toList());
		}
	}

	/*package*/ static final class SessionPreloadCoordinator{
		private final Object lock=new Object();
		private final CountDownLatch completedLatch=new CountDownLatch(1);
		private final List<Runnable> completionCallbacks=new ArrayList<>();
		private final Runnable hydrationTask;
		private final Consumer<Runnable> asyncScheduler;
		private final BooleanSupplier isOnWorkerThread;
		@Nullable
		private final Runnable onHydrationComplete;
		@Nullable
		private final Consumer<Throwable> errorHandler;
		private boolean scheduled;
		private boolean started;
		private volatile boolean completed;

		SessionPreloadCoordinator(
				Runnable hydrationTask,
				Consumer<Runnable> asyncScheduler,
				BooleanSupplier isOnWorkerThread,
				@Nullable Runnable onHydrationComplete,
				@Nullable Consumer<Throwable> errorHandler){
			this.hydrationTask=hydrationTask;
			this.asyncScheduler=asyncScheduler;
			this.isOnWorkerThread=isOnWorkerThread;
			this.onHydrationComplete=onHydrationComplete;
			this.errorHandler=errorHandler;
		}

		void startAsync(@Nullable Runnable onComplete){
			boolean shouldSchedule=false;
			boolean alreadyCompleted=false;
			synchronized(lock){
				if(completed){
					alreadyCompleted=true;
				}else{
					if(onComplete!=null){
						completionCallbacks.add(onComplete);
					}
					if(!scheduled){
						scheduled=true;
						shouldSchedule=true;
					}
				}
			}
			if(alreadyCompleted){
				if(onComplete!=null){
					if(isOnWorkerThread.getAsBoolean()){
						runSafe(onComplete);
					}else{
						asyncScheduler.accept(()->runSafe(onComplete));
					}
				}
				return;
			}
			if(shouldSchedule){
				asyncScheduler.accept(this::runHydrationIfNeeded);
			}
		}

		void awaitLoaded(){
			if(completed){
				return;
			}
			if(isOnWorkerThread.getAsBoolean()){
				runHydrationIfNeeded();
				return;
			}
			startAsync(null);
			boolean interrupted=false;
			while(true){
				try{
					completedLatch.await();
					break;
				}catch(InterruptedException e){
					interrupted=true;
				}
			}
			if(interrupted){
				Thread.currentThread().interrupt();
			}
		}

		boolean isCompleted(){
			return completed;
		}

		private void runHydrationIfNeeded(){
			synchronized(lock){
				if(completed || started){
					return;
				}
				started=true;
			}
			List<Runnable> callbacksToRun;
			try{
				hydrationTask.run();
			}catch(Throwable t){
				if(errorHandler!=null){
					errorHandler.accept(t);
				}
			}finally{
				synchronized(lock){
					completed=true;
					callbacksToRun=new ArrayList<>(completionCallbacks);
					completionCallbacks.clear();
				}
				completedLatch.countDown();
			}
			if(onHydrationComplete!=null){
				runSafe(onHydrationComplete);
			}
			for(Runnable cb : callbacksToRun){
				runSafe(cb);
			}
		}

		private void runSafe(Runnable action){
			try{
				action.run();
			}catch(Throwable t){
				if(errorHandler!=null){
					errorHandler.accept(t);
				}
			}
		}
	}

	private static final AccountSessionManager instance=new AccountSessionManager();

	private final ConcurrentHashMap<String, AccountSession> sessions=new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, List<EmojiCategory>> customEmojis=new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, EmojiLoadState> emojiLoadStates=new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, Long> instancesLastUpdated=new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, Instance> instances=new ConcurrentHashMap<>();
	private MastodonAPIController unauthenticatedApiController=new MastodonAPIController(null);
	private Instance authenticatingInstance;
	private Application authenticatingApp;
	private boolean authenticatingForSignup;
	private String authenticatingState;
	private String authenticatingCodeVerifier;
	private volatile String lastActiveAccountID;
	private SharedPreferences prefs;
	private volatile boolean loadedInstances;
	private DatabaseHelper db;
	private final Runnable databaseCloseRunnable=this::closeDatabase;
	private final Object databaseLock=new Object();
	private final Object shortcutUpdateLock=new Object();
	private final SessionPreloadCoordinator preloadCoordinator;

	public static AccountSessionManager getInstance(){
		return instance;
	}

	public static void preloadAsync(){
		preloadAsync(null);
	}

	public static void preloadAsync(@Nullable Runnable onComplete){
		getInstance().preloadCoordinator.startAsync(onComplete);
	}

	public static String getRedirectURI(){
		StringBuilder builder=new StringBuilder();
		// MAMMUT: must match the ${oAuthScheme} manifest placeholder, otherwise the browser has
		// no handler for the redirect and the authorization flow silently dead-ends.
		builder.append("mammut-android-");
		if(BuildConfig.BUILD_TYPE.equals("debug") || BuildConfig.BUILD_TYPE.equals("githubDebug") || BuildConfig.BUILD_TYPE.equals("screenshotsUiTest")){
			builder.append("debug-");
		}else if(BuildConfig.BUILD_TYPE.equals("nightly")){
			builder.append("nightly-");
		}
		builder.append("auth://callback");
		return builder.toString();
	}

	private AccountSessionManager(){
		prefs=MastodonApp.context.getSharedPreferences("account_manager", Context.MODE_PRIVATE);
		lastActiveAccountID=prefs.getString("lastActiveAccount", null);
		preloadCoordinator=new SessionPreloadCoordinator(
				this::hydrateFromDatabase,
				r->CacheController.databaseThread.postRunnable(r, 0),
				()->Thread.currentThread()==CacheController.databaseThread,
				this::maybeUpdateShortcutsAsync,
				t->Log.w(TAG, "Async session preload error", t)
		);
		preloadCoordinator.startAsync(null);
	}

	private void hydrateFromDatabase(){
		runWithDatabase(db->{
			HashSet<String> domains=new HashSet<>();
			try(Cursor cursor=db.query("accounts", null, null, null, null, null, null)){
				ContentValues values=new ContentValues();
				while(cursor.moveToNext()){
					values.clear();
					DatabaseUtils.cursorRowToContentValues(cursor, values);
					AccountSession session=new AccountSession(values);
					domains.add(CustomEmojiLoader.normalizeDomain(session.domain));
					sessions.put(session.getID(), session);
				}
			}
			readInstanceInfo(db, domains);
		});
	}

	private void ensureLoaded(){
		preloadCoordinator.awaitLoaded();
	}

	public void addAccount(Instance instance, Token token, Account self, Application app, AccountActivationInfo activationInfo){
		ensureLoaded();
		String normalizedDomain=CustomEmojiLoader.normalizeDomain(instance.getDomain());
		instances.put(normalizedDomain, instance);
		runOnDbThread(db->insertInstanceIntoDatabase(db, normalizedDomain, instance, null, 0));
		AccountSession session=new AccountSession(token, self, app, instance.getDomain(), activationInfo==null, activationInfo);
		sessions.put(session.getID(), session);
		lastActiveAccountID=session.getID();
		prefs.edit().putString("lastActiveAccount", lastActiveAccountID).apply();
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			session.toContentValues(values);
			db.insertWithOnConflict("accounts", null, values, SQLiteDatabase.CONFLICT_REPLACE);
		});
		updateInstanceEmojis(instance, instance.getDomain());
		// MAMMUT: port from upstream master — register new accounts with UnifiedPush when in use
		if(UnifiedPushHelper.isUnifiedPushEnabled(MastodonApp.context)){
			String vapid=UnifiedPushHelper.resolveVapidKey(instance, session.app);
			try{
				org.unifiedpush.android.connector.UnifiedPush.register(MastodonApp.context, session.getID(), session.self.fqn, vapid);
			}catch(RuntimeException x){
				Log.e(TAG, "addAccount: UnifiedPush registration failed", x);
			}
		}else if(PushSubscriptionManager.arePushNotificationsAvailable()){
			session.getPushSubscriptionManager().registerAccountForPush(null);
		}
		maybeUpdateShortcutsAsync();
	}

	@NonNull
	public List<AccountSession> getLoggedInAccounts(){
		ensureLoaded();
		return new ArrayList<>(sessions.values());
	}

	@NonNull
	public AccountSession getAccount(String id){
		ensureLoaded();
		AccountSession session=sessions.get(id);
		if(session==null)
			throw new IllegalStateException("Account session "+id+" not found");
		return session;
	}

	public static AccountSession get(String id){
		return getInstance().getAccount(id);
	}

	@Nullable
	public AccountSession tryGetAccount(String id){
		ensureLoaded();
		return sessions.get(id);
	}

	@Nullable
	public AccountSession getLastActiveAccount(){
		ensureLoaded();
		if(sessions.isEmpty() || lastActiveAccountID==null)
			return null;
		if(!sessions.containsKey(lastActiveAccountID)){
			// TODO figure out why this happens. It should not be possible.
			lastActiveAccountID=getLoggedInAccounts().get(0).getID();
			prefs.edit().putString("lastActiveAccount", lastActiveAccountID).apply();
		}
		return getAccount(lastActiveAccountID);
	}

	public String getLastActiveAccountID(){
		return lastActiveAccountID;
	}

	public void setLastActiveAccountID(String id){
		ensureLoaded();
		if(!sessions.containsKey(id))
			throw new IllegalStateException("Account session "+id+" not found");
		lastActiveAccountID=id;
		prefs.edit().putString("lastActiveAccount", id).apply();
	}

	public void removeAccount(String id){
		AccountSession session=getAccount(id);
		session.getCacheController().closeAndDeleteDatabase();
		org.joinmastodon.android.drafts.DraftStore.deleteAllForAccount(MastodonApp.context, id);
		MastodonApp.context.getSharedPreferences(id, 0).edit().clear().commit();
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N){
			MastodonApp.context.deleteSharedPreferences(id);
		}else{
			String dataDir=MastodonApp.context.getApplicationInfo().dataDir;
			if(dataDir!=null){
				File prefsDir=new File(dataDir, "shared_prefs");
				new File(prefsDir, id+".xml").delete();
			}
		}
		sessions.remove(id);
		String removedDomain=CustomEmojiLoader.normalizeDomain(session.domain);
		boolean domainStillUsed=false;
		for(AccountSession s:sessions.values()){
			if(removedDomain.equals(CustomEmojiLoader.normalizeDomain(s.domain))){
				domainStillUsed=true;
				break;
			}
		}
		if(!domainStillUsed){
			CustomEmojiLoader.removeDomain(removedDomain, customEmojis, emojiLoadStates, instancesLastUpdated);
		}
		if(id.equals(lastActiveAccountID)){
			if(sessions.isEmpty())
				lastActiveAccountID=null;
			else
				lastActiveAccountID=getLoggedInAccounts().get(0).getID();
			prefs.edit().putString("lastActiveAccount", lastActiveAccountID).apply();
		}
		runOnDbThread(db->{
			db.delete("accounts", "`id`=?", new String[]{id});
			db.delete("instances", "`domain` NOT IN (SELECT DISTINCT `domain` FROM `accounts`)", new String[]{});
		});
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){
			NotificationManager nm=MastodonApp.context.getSystemService(NotificationManager.class);
			try{
				nm.deleteNotificationChannelGroup(id);
			}catch(Exception ignore){}
		}
		maybeUpdateShortcutsAsync();
		E.post(new AccountLoggedOutEvent(id));
	}

	@NonNull
	public MastodonAPIController getUnauthenticatedApiController(){
		return unauthenticatedApiController;
	}

	public void authenticate(Activity activity, Instance instance){
		authenticateInternal(activity, instance, false, null);
	}

	/**
	 * MAMMUT: Mastodon 5.0 OAuth sign-up flow ({@code /oauth/authorize?prompt=create}).
	 */
	public void authenticateForSignup(Activity activity, Instance instance, @Nullable String inviteCode){
		authenticateInternal(activity, instance, true, inviteCode);
	}

	private void authenticateInternal(Activity activity, Instance instance, boolean isSignup, @Nullable String inviteCode){
		clearAuthenticatingSession();
		authenticatingInstance=instance;
		authenticatingForSignup=isSignup;
		new CreateOAuthApp()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Application result){
						authenticate(activity, instance, result, isSignup, inviteCode);
					}

					@Override
					public void onError(ErrorResponse error){
						clearAuthenticatingSession();
						error.showToast(activity);
					}
				})
				.wrapProgress(activity, R.string.preparing_auth, false)
				.execNoAuth(instance.getDomain());
	}

	public void authenticate(Activity activity, Instance instance, Application clientApp){
		authenticate(activity, instance, clientApp, false, null);
	}

	public void authenticate(Activity activity, Instance instance, Application clientApp, boolean isSignup, @Nullable String inviteCode){
		clearAuthenticatingSession();
		String state=OAuthAuthorizeUrl.generateRandomToken();
		String codeVerifier=OAuthAuthorizeUrl.generateRandomToken();
		String codeChallenge=OAuthAuthorizeUrl.deriveCodeChallenge(codeVerifier);
		Uri uri=Uri.parse(OAuthAuthorizeUrl.build(
				instance.getDomain(), clientApp.clientId, REDIRECT_URI, SCOPE,
				state, codeChallenge, isSignup, inviteCode));
		authenticatingInstance=instance;
		authenticatingApp=clientApp;
		authenticatingForSignup=isSignup;
		authenticatingState=state;
		authenticatingCodeVerifier=codeVerifier;

		try{
			new CustomTabsIntent.Builder()
					.setShareState(CustomTabsIntent.SHARE_STATE_OFF)
					.setShowTitle(true)
					.build()
					.launchUrl(activity, uri);
		}catch(ActivityNotFoundException x){
			clearAuthenticatingSession();
			Toast.makeText(activity, R.string.no_app_to_handle_action, Toast.LENGTH_SHORT).show();
		}
	}

	public boolean isSelf(String id, Account other){
		return getAccount(id).self.id.equals(other.id);
	}

	public Instance getAuthenticatingInstance(){
		return authenticatingInstance;
	}

	public Application getAuthenticatingApp(){
		return authenticatingApp;
	}

	public boolean isAuthenticatingForSignup(){
		return authenticatingForSignup;
	}

	@Nullable
	public String getAuthenticatingState(){
		return authenticatingState;
	}

	@Nullable
	public String getAuthenticatingCodeVerifier(){
		return authenticatingCodeVerifier;
	}

	public void clearAuthenticatingSession(){
		authenticatingInstance=null;
		authenticatingApp=null;
		authenticatingForSignup=false;
		authenticatingState=null;
		authenticatingCodeVerifier=null;
	}

	public void maybeUpdateLocalInfo(){
		ensureLoaded();
		long now=System.currentTimeMillis();
		HashSet<String> domains=new HashSet<>();
		for(AccountSession session:sessions.values()){
			domains.add(CustomEmojiLoader.normalizeDomain(session.domain));
			if(now-session.infoLastUpdated>24L*3600_000L){
				updateSessionLocalInfo(session);
			}
			if(!session.getLocalPreferences().serverSideFiltersSupported && now-session.filtersLastUpdated>3600_000L){
				updateSessionWordFilters(session);
			}
		}
		if(loadedInstances){
			maybeUpdateInstanceInfo(domains);
		}
	}

	private void maybeUpdateInstanceInfo(Set<String> domains){
		long now=System.currentTimeMillis();
		for(String rawDomain:domains){
			String domain=CustomEmojiLoader.normalizeDomain(rawDomain);
			Long lastUpdated=instancesLastUpdated.get(domain);
			if(lastUpdated==null || now-lastUpdated>24L*3600_000L){
				updateInstanceInfo(domain);
			}
		}
	}

	/*package*/ void updateSessionLocalInfo(AccountSession session){
		new GetOwnAccount()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Account result){
						session.self=result;
						session.infoLastUpdated=System.currentTimeMillis();
						runOnDbThread(db->{
							ContentValues values=new ContentValues();
							values.put("account_obj", MastodonAPIController.gson.toJson(result));
							values.put("info_last_updated", session.infoLastUpdated);
							db.update("accounts", values, "`id`=?", new String[]{session.getID()});
						});
					}

					@Override
					public void onError(ErrorResponse error){

					}
				})
				.exec(session.getID());
	}

	private void updateSessionWordFilters(AccountSession session){
		new GetLegacyFilters()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(List<LegacyFilter> result){
						session.wordFilters=result;
						session.filtersLastUpdated=System.currentTimeMillis();
						runOnDbThread(db->{
							ContentValues values=new ContentValues();
							values.put("legacy_filters", new JsonObjectBuilder()
									.add("filters", MastodonAPIController.gson.toJsonTree(session.wordFilters))
									.add("updated", session.filtersLastUpdated)
									.build()
									.toString());
							db.update("accounts", values, "`id`=?", new String[]{session.getID()});
						});
					}

					@Override
					public void onError(ErrorResponse error){

					}
				})
				.exec(session.getID());
	}

	public void updateInstanceInfo(String domain){
		String key=CustomEmojiLoader.normalizeDomain(domain);
		loadInstanceInfo(key, new Callback<>(){
					@Override
					public void onSuccess(Instance instance){
						instances.put(key, instance);
						runOnDbThread(db->insertInstanceIntoDatabase(db, key, instance, null, 0));
						updateInstanceEmojis(instance, key);
					}

					@Override
					public void onError(ErrorResponse error){

					}
				});
	}

	private void updateInstanceEmojis(Instance instance, String domain){
		String key=CustomEmojiLoader.normalizeDomain(domain);
		GetCustomEmojis getCustomEmojisRequest=(GetCustomEmojis)new GetCustomEmojis()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(List<Emoji> result){
						long lastUpdated=System.currentTimeMillis();
						CustomEmojiLoader.completeNetworkEmojiLoad(key, result, lastUpdated, customEmojis, emojiLoadStates, instancesLastUpdated);
						runOnDbThread(db->insertInstanceIntoDatabase(db, key, instance, result, lastUpdated));
						E.post(new EmojiUpdatedEvent(key));
					}

					@Override
					public void onError(ErrorResponse error){

					}
				});

		sessions.values().stream().filter(session->session.domain.equalsIgnoreCase(key)).findFirst().ifPresentOrElse(
				(session)->getCustomEmojisRequest.exec(key, session.token),
				()->getCustomEmojisRequest.execNoAuth(key)
		);
	}

	private void readInstanceInfo(SQLiteDatabase db, Set<String> domains){
		List<List<String>> batches=CustomEmojiLoader.partitionNormalizedDomains(domains, CustomEmojiLoader.INSTANCE_QUERY_BATCH_SIZE);
		HashSet<String> normalizedDomains=new HashSet<>();
		for(List<String> batch : batches){
			normalizedDomains.addAll(batch);
			String sql=CustomEmojiLoader.buildBatchedInstanceInfoSql(batch.size());
			String[] args=batch.toArray(new String[0]);
			try(Cursor cursor=db.rawQuery(sql, args)){
				ContentValues values=new ContentValues();
				while(cursor.moveToNext()){
					values.clear();
					DatabaseUtils.cursorRowToContentValues(cursor, values);
					String domain=CustomEmojiLoader.normalizeDomain(values.getAsString("domain"));
					if(domain.isEmpty())
						continue;
					try{
						Integer version=values.getAsInteger("version");
						if(version==null)
							continue;
						Instance instance=CustomEmojiLoader.parseInstance(MastodonAPIController.gson, values.getAsString("instance_obj"), version);
						if(instance!=null){
							instances.put(domain, instance);
							Long lastUpdated=values.getAsLong("last_updated");
							if(lastUpdated!=null && lastUpdated>0){
								instancesLastUpdated.put(domain, lastUpdated);
							}
						}
					}catch(Exception ex){
						Log.d(TAG, "readInstanceInfo failed for "+domain, ex);
						// instancesLastUpdated will not contain that domain, so instance data will be forced to be reloaded
					}
				}
			}catch(Exception ex){
				Log.d(TAG, "readInstanceInfo batch query failed", ex);
				// instancesLastUpdated will not contain those domains, so instance data will be forced to be reloaded
			}
		}
		if(!loadedInstances){
			loadedInstances=true;
			if(!normalizedDomains.isEmpty()){
				MastodonAPIController.runInBackground(()->maybeUpdateInstanceInfo(normalizedDomains));
			}
		}
		for(String domain : normalizedDomains){
			loadCustomEmojisAsync(domain);
		}
	}

	public EmojiLoadState getCustomEmojiLoadState(String domain){
		return emojiLoadStates.getOrDefault(CustomEmojiLoader.normalizeDomain(domain), EmojiLoadState.UNLOADED);
	}

	public boolean areCustomEmojisLoaded(String domain){
		return getCustomEmojiLoadState(domain)==EmojiLoadState.LOADED;
	}

	public boolean loadCustomEmojisAsync(String domain){
		String key=CustomEmojiLoader.normalizeDomain(domain);
		if(!CustomEmojiLoader.tryBeginEmojiLoad(key, emojiLoadStates))
			return false;
		runOnDbThread(
				db->readCustomEmojisFromDatabase(db, key),
				()->CustomEmojiLoader.completeDiskEmojiLoad(key, null, null, customEmojis, emojiLoadStates, instancesLastUpdated,
						d->UiUtils.runOnUiThread(()->E.post(new EmojiUpdatedEvent(d))))
		);
		return true;
	}

	private void readCustomEmojisFromDatabase(SQLiteDatabase db, String domain){
		final int maxEmojiLength=500000;
		List<Emoji> parsedEmojis=null;
		Long lastUpdated=null;
		try(Cursor cursor=db.rawQuery(
				"SELECT substr(emojis,1,?) AS emojis, length(emojis) AS emoji_length, last_updated FROM instances WHERE `domain` = ?",
				new String[]{String.valueOf(maxEmojiLength), domain})){
			if(cursor.moveToFirst()){
				String emojiPart=cursor.getString(0);
				int emojiStringLength=cursor.getInt(1);
				if(!cursor.isNull(2)){
					lastUpdated=cursor.getLong(2);
				}
				if(!TextUtils.isEmpty(emojiPart)){
					StringBuilder emojiSB=new StringBuilder(Math.max(emojiStringLength, emojiPart.length()));
					emojiSB.append(emojiPart);
					//get emoji in chunks of 1MB if it didn't fit in the first query
					if(emojiStringLength>maxEmojiLength){
						final int pagesize=1000000;
						for(int start=maxEmojiLength+1; start<=emojiStringLength; start+=pagesize){
							try(Cursor emojiCursor=db.rawQuery("SELECT substr(emojis,?, ?) FROM instances WHERE `domain` = ?", new String[]{String.valueOf(start), String.valueOf(pagesize), domain})){
								if(emojiCursor.moveToNext()){
									String chunk=emojiCursor.getString(0);
									if(chunk!=null)
										emojiSB.append(chunk);
								}
							}
						}
					}
					parsedEmojis=MastodonAPIController.gson.fromJson(emojiSB.toString(), new TypeToken<List<Emoji>>(){}.getType());
				}
			}
		}catch(Exception ex){
			Log.d(TAG, "readCustomEmojisFromDatabase failed for "+domain, ex);
		}
		boolean applied=CustomEmojiLoader.completeDiskEmojiLoad(domain, parsedEmojis, lastUpdated, customEmojis, emojiLoadStates, instancesLastUpdated,
				d->UiUtils.runOnUiThread(()->E.post(new EmojiUpdatedEvent(d))));
		if(applied && parsedEmojis==null && lastUpdated!=null && lastUpdated>0){
			updateInstanceInfo(domain);
		}
	}

	public List<EmojiCategory> getCustomEmojis(String domain){
		if(domain==null)
			return Collections.emptyList();
		String key=CustomEmojiLoader.normalizeDomain(domain);
		if(getCustomEmojiLoadState(key)==EmojiLoadState.UNLOADED){
			loadCustomEmojisAsync(key);
		}
		List<EmojiCategory> r=customEmojis.get(key);
		return r==null ? Collections.emptyList() : r;
	}

	public Instance getInstanceInfo(String domain){
		ensureLoaded();
		String key=domain==null ? "" : domain.toLowerCase(java.util.Locale.US);
		Instance i=instances.get(key);
		if(i==null && domain!=null)
			i=instances.get(domain);
		if(i!=null)
			return i;
		Log.e(TAG, "Instance info for "+domain+" was not found. This should normally never happen. Returning fake instance object");
		if(BuildConfig.DEBUG)
			throw new IllegalStateException("Instance info for "+domain+" missing");
		InstanceV1 fake=new InstanceV1();
		fake.uri=fake.title=domain;
		fake.description=fake.version=fake.email="";
		updateInstanceInfo(domain);
		return fake;
	}

	public void updateAccountInfo(String id, Account account){
		AccountSession session=getAccount(id);
		session.self=account;
		session.infoLastUpdated=System.currentTimeMillis();
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			values.put("account_obj", MastodonAPIController.gson.toJson(account));
			values.put("info_last_updated", session.infoLastUpdated);
			db.update("accounts", values, "`id`=?", new String[]{session.getID()});
		});
	}

	public void updateAccountPreferences(String id, Preferences prefs){
		AccountSession session=getAccount(id);
		session.preferences=prefs;
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			values.put("preferences", MastodonAPIController.gson.toJson(prefs));
			db.update("accounts", values, "`id`=?", new String[]{session.getID()});
		});
	}

	public void writeAccountPushSettings(String id){
		AccountSession session=getAccount(id);
		runWithDatabase(db->{ // Called from a background thread anyway
			ContentValues values=new ContentValues();
			values.put("push_keys", new JsonObjectBuilder()
					.add("auth", session.pushAuthKey)
					.add("private", session.pushPrivateKey)
					.add("public", session.pushPublicKey)
					.build()
					.toString());
			values.put("push_subscription", MastodonAPIController.gson.toJson(session.pushSubscription));
			values.put("flags", session.getFlagsForDatabase());
			values.put("push_id", session.pushAccountID);
			db.update("accounts", values, "`id`=?", new String[]{id});
		});
	}

	public void writeAccountActivationInfo(String id){
		AccountSession session=getAccount(id);
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			values.put("activation_info", MastodonAPIController.gson.toJson(session.activationInfo));
			values.put("flags", session.getFlagsForDatabase());
			db.update("accounts", values, "`id`=?", new String[]{id});
		});
	}

	private void maybeUpdateShortcutsAsync(){
		if(Build.VERSION.SDK_INT<26)
			return;
		MastodonAPIController.runInBackground(this::maybeUpdateShortcuts);
	}

	private void maybeUpdateShortcuts(){
		if(Build.VERSION.SDK_INT<26)
			return;
		synchronized(shortcutUpdateLock){
			ShortcutManager sm=MastodonApp.context.getSystemService(ShortcutManager.class);
			if(sm==null)
				return;
			if((sm.getDynamicShortcuts().isEmpty() || BuildConfig.DEBUG) && !sessions.isEmpty()){
				// There are no shortcuts, but there are accounts. Add a compose shortcut.
				ShortcutInfo compose=new ShortcutInfo.Builder(MastodonApp.context, "compose")
						.setActivity(ComponentName.createRelative(MastodonApp.context, MainActivity.class.getName()))
						.setShortLabel(MastodonApp.context.getString(R.string.new_post))
						.setIcon(Icon.createWithResource(MastodonApp.context, R.mipmap.ic_shortcut_compose))
						.setIntent(new Intent(MastodonApp.context, MainActivity.class)
								.setAction(Intent.ACTION_MAIN)
								.putExtra("compose", true))
						.build();
				ShortcutInfo explore=new ShortcutInfo.Builder(MastodonApp.context, "explore")
						.setActivity(ComponentName.createRelative(MastodonApp.context, MainActivity.class.getName()))
						.setShortLabel(MastodonApp.context.getString(R.string.tab_search))
						.setIcon(Icon.createWithResource(MastodonApp.context, R.mipmap.ic_shortcut_explore))
						.setIntent(new Intent(MastodonApp.context, MainActivity.class)
								.setAction(Intent.ACTION_MAIN)
								.putExtra("explore", true))
						.build();
				sm.setDynamicShortcuts(List.of(compose, explore));
			}else if(sessions.isEmpty()){
				// There are shortcuts, but no accounts. Disable existing shortcuts.
				sm.disableShortcuts(List.of("compose", "explore"), MastodonApp.context.getString(R.string.err_not_logged_in));
			}else{
				sm.enableShortcuts(List.of("compose", "explore"));
			}
		}
	}

	private void closeDelayed(){
		CacheController.databaseThread.postRunnable(databaseCloseRunnable, 10_000);
	}

	public void closeDatabase(){
		synchronized(databaseLock){
			if(db!=null){
				if(BuildConfig.DEBUG)
					Log.d(TAG, "closeDatabase");
				db.close();
				db=null;
			}
		}
	}

	private void cancelDelayedClose(){
		android.os.Handler h=CacheController.databaseThread.handler;
		if(h!=null)
			h.removeCallbacks(databaseCloseRunnable);
	}

	private SQLiteDatabase getOrOpenDatabase(){
		if(db==null)
			db=new DatabaseHelper();
		return db.getWritableDatabase();
	}

	private void runOnDbThread(DatabaseRunnable r){
		runOnDbThread(r, null);
	}

	private void runOnDbThread(DatabaseRunnable r, @Nullable Runnable onError){
		CacheController.databaseThread.postRunnable(()->{
			boolean failed=false;
			synchronized(databaseLock){
				cancelDelayedClose();
				try{
					SQLiteDatabase db=getOrOpenDatabase();
					r.run(db);
				}catch(IOException|RuntimeException x){
					failed=true;
					Log.w(TAG, x);
				}finally{
					closeDelayed();
				}
			}
			if(failed && onError!=null){
				onError.run();
			}
		}, 0);
	}

	private void runWithDatabase(DatabaseRunnable r){
		synchronized(databaseLock){
			cancelDelayedClose();
			try{
				SQLiteDatabase db=getOrOpenDatabase();
				r.run(db);
			}catch(SQLiteException|IOException x){
				Log.w(TAG, x);
			}finally{
				closeDelayed();
			}
		}
	}

	public void runIfDonationCampaignNotDismissed(String id, Runnable action){
		runOnDbThread(db->{
			try(Cursor cursor=db.query("dismissed_donation_campaigns", null, "id=?", new String[]{id}, null, null, null)){
				if(!cursor.moveToFirst()){
					UiUtils.runOnUiThread(action);
				}
			}
		});
	}

	public void markDonationCampaignAsDismissed(String id){
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			values.put("id", id);
			values.put("dismissed_at", System.currentTimeMillis());
			db.insert("dismissed_donation_campaigns", null, values);
		});
	}

	public void clearDismissedDonationCampaigns(){
		runOnDbThread(db->db.delete("dismissed_donation_campaigns", null, null));
	}

	public void clearInstanceInfo(){
		CustomEmojiLoader.clear(customEmojis, emojiLoadStates, instancesLastUpdated);
		runOnDbThread(db->db.delete("instances", null, null));
	}

	private static void insertInstanceIntoDatabase(SQLiteDatabase db, String domain, Instance instance, List<Emoji> emojis, long lastUpdated){
		ContentValues values=new ContentValues();
		values.put("domain", CustomEmojiLoader.normalizeDomain(domain));
		values.put("instance_obj", MastodonAPIController.gson.toJson(instance));
		if(emojis!=null)
			values.put("emojis", MastodonAPIController.gson.toJson(emojis));
		values.put("last_updated", lastUpdated);
		values.put("version", instance.getVersion());
		db.insertWithOnConflict("instances", null, values, SQLiteDatabase.CONFLICT_REPLACE);
	}

	private static AccountSession findAnySessionForDomain(String domain){
		AccountSessionManager mgr=getInstance();
		mgr.ensureLoaded();
		for(AccountSession session:mgr.sessions.values()){
			if(domain.equalsIgnoreCase(session.domain))
				return session;
		}
		return null;
	}

	public static APIRequest<Instance> loadInstanceInfo(String domain, Callback<Instance> callback){
		final WrapperRequest<Instance> wrapper=new WrapperRequest<>();
		AccountSession session=findAnySessionForDomain(domain);
		MastodonAPIRequest<?> req=new GetInstanceV2()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(InstanceV2 result){
						wrapper.wrappedRequest=null;
						callback.onSuccess(result);
					}

					@Override
					public void onError(ErrorResponse error){
						if(error instanceof MastodonErrorResponse mr && mr.httpStatus==404){
							// Mastodon pre-4.0 or a non-Mastodon server altogether. Let's try /api/v1/instance
							MastodonAPIRequest<?> fallbackReq=new GetInstanceV1()
									.setCallback(new Callback<>(){
										@Override
										public void onSuccess(InstanceV1 result){
											wrapper.wrappedRequest=null;
											callback.onSuccess(result);
										}

										@Override
										public void onError(ErrorResponse error){
											wrapper.wrappedRequest=null;
											callback.onError(error);
										}
									});
							wrapper.wrappedRequest=fallbackReq;
							if(session!=null)
								fallbackReq.exec(session.getID());
							else
								fallbackReq.execNoAuth(domain);
						}else{
							wrapper.wrappedRequest=null;
							callback.onError(error);
						}
					}
				});
		wrapper.wrappedRequest=req;
		if(session!=null)
			req.exec(session.getID());
		else
			req.execNoAuth(domain);
		return wrapper;
	}

	private static class DatabaseHelper extends SQLiteOpenHelper{
		public DatabaseHelper(){
			super(MastodonApp.context, "accounts.db", null, DB_VERSION);
		}

		@Override
		public void onCreate(SQLiteDatabase db){
			db.execSQL("""
						CREATE TABLE `dismissed_donation_campaigns` (
							`id` text PRIMARY KEY,
							`dismissed_at` bigint
						)""");
			createAccountsTable(db);
			db.execSQL("""
						CREATE TABLE `instances` (
							`domain` text PRIMARY KEY,
							`instance_obj` text,
							`emojis` text,
							`last_updated` bigint,
							`version` integer NOT NULL DEFAULT 1
						)""");
			maybeMigrateAccounts(db);
		}

		@Override
		public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion){
			if(oldVersion<2){
				createAccountsTable(db);
				db.execSQL("""
						CREATE TABLE `instances` (
							`domain` text PRIMARY KEY,
							`instance_obj` text,
							`emojis` text,
							`last_updated` bigint
						)""");
				maybeMigrateAccounts(db);
			}
			if(oldVersion<3){
				db.execSQL("ALTER TABLE `instances` ADD `version` integer NOT NULL DEFAULT 1");
			}
		}

		private void createAccountsTable(SQLiteDatabase db){
			db.execSQL("""
						CREATE TABLE `accounts` (
							`id` text PRIMARY KEY,
							`domain` text,
							`account_obj` text,
							`token` text,
							`application` text,
							`info_last_updated` bigint,
							`flags` bigint,
							`push_keys` text,
							`push_subscription` text,
							`legacy_filters` text DEFAULT NULL,
							`push_id` text,
							`activation_info` text,
							`preferences` text
						)""");
		}

		private void maybeMigrateAccounts(SQLiteDatabase db){
			File accountsFile=new File(MastodonApp.context.getFilesDir(), "accounts.json");
			if(accountsFile.exists()){
				HashSet<String> domains=new HashSet<>();
				try(FileInputStream in=new FileInputStream(accountsFile)){
					JsonObject jobj=JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
					ContentValues values=new ContentValues();
					JsonArray accounts=jobj.has("a") ? jobj.getAsJsonArray("a") : jobj.getAsJsonArray("accounts");
					for(JsonElement jacc:accounts){
						AccountSession session=MastodonAPIController.gson.fromJson(jacc, AccountSession.class);
						domains.add(session.domain.toLowerCase());
						session.toContentValues(values);
						db.insertWithOnConflict("accounts", null, values, SQLiteDatabase.CONFLICT_REPLACE);
					}
				}catch(Exception x){
					Log.e(TAG, "Error migrating accounts", x);
					return;
				}
				accountsFile.delete();
				for(String domain:domains){
					File file=new File(MastodonApp.context.getFilesDir(), "instance_"+domain.replace('.', '_')+".json");
					try(FileInputStream in=new FileInputStream(file)){
						JsonObject jobj=JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
						insertInstanceIntoDatabase(db, domain, MastodonAPIController.gson.fromJson(jobj.get(jobj.has("instance") ? "instance" : "a"), Instance.class),
								MastodonAPIController.gson.fromJson(jobj.get("emojis"), new TypeToken<>(){}.getType()), jobj.get("last_updated").getAsLong());
					}catch(Exception x){
						Log.w(TAG, "Error reading instance info file for "+domain, x);
					}
					file.delete();
				}
			}
		}
	}
}
