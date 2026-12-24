package org.joinmastodon.android.api.session;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.E;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.CacheController;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.PushSubscriptionManager;
import org.joinmastodon.android.api.StatusInteractionController;
import org.joinmastodon.android.api.gson.JsonObjectBuilder;
import org.joinmastodon.android.api.requests.accounts.GetPreferences;
import org.joinmastodon.android.api.requests.accounts.UpdateAccountCredentialsPreferences;
import org.joinmastodon.android.api.requests.markers.GetMarkers;
import org.joinmastodon.android.api.requests.markers.SaveMarkers;
import org.joinmastodon.android.api.requests.oauth.RevokeOauthToken;
import org.joinmastodon.android.api.requests.tags.GetFollowedTags;
import org.joinmastodon.android.events.FollowedHashtagsUpdatedEvent;
import org.joinmastodon.android.events.HomeMarkerUpdatedEvent;
import org.joinmastodon.android.events.NotificationsMarkerUpdatedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Application;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterResult;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.LegacyFilter;
import org.joinmastodon.android.model.Preferences;
import org.joinmastodon.android.model.PushSubscription;
import org.joinmastodon.android.model.Role;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.TimelineMarkers;
import org.joinmastodon.android.model.Token;
import org.joinmastodon.android.utils.ObjectIdComparator;
import org.joinmastodon.android.utils.TimelineReasonResolver;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class AccountSession{
	private static final String TAG="AccountSession";
	private static final int MIN_DAYS_ACCOUNT_AGE_FOR_DONATIONS=28;

	public static final int FLAG_ACTIVATED=1;
	public static final int FLAG_NEED_UPDATE_PUSH_SETTINGS=1 << 1;
	public static final int FLAG_NEED_RE_REGISTER_PUSH=1 << 2;

	@SerializedName(value="token", alternate="a")
	public Token token;
	@SerializedName(value="self", alternate="b")
	public Account self;
	@SerializedName(value="domain", alternate="c")
	public String domain;
	@SerializedName(value="app", alternate="d")
	public Application app;
	@SerializedName(value="info_last_updated", alternate="e")
	public long infoLastUpdated;
	@SerializedName(value="activated", alternate="f")
	public boolean activated=true;
	@SerializedName(value="push_private_key", alternate="g")
	public String pushPrivateKey;
	@SerializedName(value="push_public_key", alternate="h")
	public String pushPublicKey;
	@SerializedName(value="push_auth_key", alternate="i")
	public String pushAuthKey;
	@SerializedName(value="push_subscription", alternate="j")
	public PushSubscription pushSubscription;
	@SerializedName(value="need_update_push_settings", alternate="k")
	public boolean needUpdatePushSettings;
	@SerializedName(value="filters_last_updated", alternate="l")
	public long filtersLastUpdated;
	@SerializedName(value="word_filters", alternate="m")
	public List<LegacyFilter> wordFilters=new ArrayList<>();
	@SerializedName(value="push_account_i_d", alternate="n")
	public String pushAccountID;
	@SerializedName(value="activation_info", alternate="o")
	public AccountActivationInfo activationInfo;
	@SerializedName(value="preferences", alternate="p")
	public Preferences preferences;
	public boolean needReRegisterForPush;
	private transient MastodonAPIController apiController;
	private transient StatusInteractionController statusInteractionController, remoteStatusInteractionController;
	private transient CacheController cacheController;
	private transient PushSubscriptionManager pushSubscriptionManager;
	private transient SharedPreferences prefs;
	private transient boolean preferencesNeedSaving;
	private transient AccountLocalPreferences localPreferences;
	private transient Set<String> followedHashtags;
	private transient long followedHashtagsLastUpdated;
	private transient boolean followedHashtagsLoading;
	private transient String latestServerHomeMarker;
	private static final long FOLLOWED_HASHTAGS_REFRESH_INTERVAL_MS=10*60*1000L;
	private static final int FOLLOWED_HASHTAGS_MAX_PAGES=10;

	AccountSession(Token token, Account self, Application app, String domain, boolean activated, AccountActivationInfo activationInfo){
		this.token=token;
		this.self=self;
		this.domain=domain;
		this.app=app;
		this.activated=activated;
		this.activationInfo=activationInfo;
		infoLastUpdated=System.currentTimeMillis();
	}

	AccountSession(){}

	AccountSession(ContentValues values){
		domain=values.getAsString("domain");
		self=MastodonAPIController.gson.fromJson(values.getAsString("account_obj"), Account.class);
		token=MastodonAPIController.gson.fromJson(values.getAsString("token"), Token.class);
		app=MastodonAPIController.gson.fromJson(values.getAsString("application"), Application.class);
		infoLastUpdated=values.getAsLong("info_last_updated");
		long flags=values.getAsLong("flags");
		activated=(flags & FLAG_ACTIVATED)==FLAG_ACTIVATED;
		needUpdatePushSettings=(flags & FLAG_NEED_UPDATE_PUSH_SETTINGS)==FLAG_NEED_UPDATE_PUSH_SETTINGS;
		needReRegisterForPush=(flags & FLAG_NEED_RE_REGISTER_PUSH)==FLAG_NEED_RE_REGISTER_PUSH;
		JsonObject pushKeys=JsonParser.parseString(values.getAsString("push_keys")).getAsJsonObject();
		if(!pushKeys.get("auth").isJsonNull() && !pushKeys.get("private").isJsonNull() && !pushKeys.get("public").isJsonNull()){
			pushAuthKey=pushKeys.get("auth").getAsString();
			pushPrivateKey=pushKeys.get("private").getAsString();
			pushPublicKey=pushKeys.get("public").getAsString();
		}
		pushSubscription=MastodonAPIController.gson.fromJson(values.getAsString("push_subscription"), PushSubscription.class);
		JsonObject legacyFilters=JsonParser.parseString(values.getAsString("legacy_filters")).getAsJsonObject();
		wordFilters=MastodonAPIController.gson.fromJson(legacyFilters.getAsJsonArray("filters"), new TypeToken<List<LegacyFilter>>(){}.getType());
		filtersLastUpdated=legacyFilters.get("updated").getAsLong();
		pushAccountID=values.getAsString("push_id");
		activationInfo=MastodonAPIController.gson.fromJson(values.getAsString("activation_info"), AccountActivationInfo.class);
		preferences=MastodonAPIController.gson.fromJson(values.getAsString("preferences"), Preferences.class);
	}

	public void toContentValues(ContentValues values){
		values.put("id", getID());
		values.put("domain", domain.toLowerCase());
		values.put("account_obj", MastodonAPIController.gson.toJson(self));
		values.put("token", MastodonAPIController.gson.toJson(token));
		values.put("application", MastodonAPIController.gson.toJson(app));
		values.put("info_last_updated", infoLastUpdated);
		values.put("flags", getFlagsForDatabase());
		values.put("push_keys", new JsonObjectBuilder()
				.add("auth", pushAuthKey)
				.add("private", pushPrivateKey)
				.add("public", pushPublicKey)
				.build()
				.toString());
		values.put("push_subscription", MastodonAPIController.gson.toJson(pushSubscription));
		values.put("legacy_filters", new JsonObjectBuilder()
				.add("filters", MastodonAPIController.gson.toJsonTree(wordFilters))
				.add("updated", filtersLastUpdated)
				.build()
				.toString());
		values.put("push_id", pushAccountID);
		values.put("activation_info", MastodonAPIController.gson.toJson(activationInfo));
		values.put("preferences", MastodonAPIController.gson.toJson(preferences));
	}

	public long getFlagsForDatabase(){
		long flags=0;
		if(activated)
			flags|=FLAG_ACTIVATED;
		if(needUpdatePushSettings)
			flags|=FLAG_NEED_UPDATE_PUSH_SETTINGS;
		if(needReRegisterForPush)
			flags|=FLAG_NEED_RE_REGISTER_PUSH;
		return flags;
	}

	public String getID(){
		return domain+"_"+self.id;
	}

	public synchronized MastodonAPIController getApiController(){
		if(apiController==null)
			apiController=new MastodonAPIController(this);
		return apiController;
	}

	public synchronized StatusInteractionController getStatusInteractionController(){
		if(statusInteractionController==null)
			statusInteractionController=new StatusInteractionController(getID());
		return statusInteractionController;
	}

	public synchronized CacheController getCacheController(){
		if(cacheController==null)
			cacheController=new CacheController(getID());
		return cacheController;
	}

	public synchronized PushSubscriptionManager getPushSubscriptionManager(){
		if(pushSubscriptionManager==null)
			pushSubscriptionManager=new PushSubscriptionManager(getID());
		return pushSubscriptionManager;
	}

	public String getFullUsername(){
		return '@'+self.username+'@'+domain;
	}

	public void reloadPreferences(Consumer<Preferences> callback){
		new GetPreferences()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Preferences result){
						preferences=result;
						if(callback!=null)
							callback.accept(result);
						AccountSessionManager.getInstance().updateAccountPreferences(getID(), result);
					}

					@Override
					public void onError(ErrorResponse error){
						Log.w(TAG, "Failed to load preferences for account "+getID()+": "+error);
					}
				})
				.exec(getID());
	}

	public synchronized SharedPreferences getRawLocalPreferences(){
		if(prefs==null)
			prefs=MastodonApp.context.getSharedPreferences(getID(), Context.MODE_PRIVATE);
		return prefs;
	}

	public void reloadNotificationsMarker(Consumer<String> callback){
		new GetMarkers()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(TimelineMarkers result){
						applyServerHomeMarker(result);
						// MAMMUT: audit R3 F7 — always complete: a missing notifications marker
						// (new account, pre-4.3 instance) or a failed request must fall back to
						// the locally saved marker, then to the "0" sentinel, so the unread
						// counter publishes a count instead of waiting forever
						String serverId=result!=null && result.notifications!=null ? result.notifications.lastReadId : null;
						String lastKnown=getLastKnownNotificationsMarker();
						String id=MarkerResolution.resolve(serverId, lastKnown);
						if(serverId!=null && !serverId.isEmpty() && lastKnown!=null && ObjectIdComparator.INSTANCE.compare(serverId, lastKnown)<0){
							// Marker moved back -- previous marker update must have failed.
							// Pretend it didn't happen and repeat the request.
							new SaveMarkers(null, id).exec(getID());
						}
						callback.accept(id);
						setNotificationsMarker(id, false);
					}

					@Override
					public void onError(ErrorResponse error){
						callback.accept(MarkerResolution.resolve(null, getLastKnownNotificationsMarker()));
					}
				})
				.exec(getID());
	}

	public void reloadHomeMarker(Consumer<String> callback){
		new GetMarkers()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(TimelineMarkers result){
						String resolved=applyServerHomeMarker(result);
						if(callback!=null)
							callback.accept(resolved);
					}

					@Override
					public void onError(ErrorResponse error){
						if(callback!=null){
							String lastKnown=getLastKnownHomeMarker();
							callback.accept(HomeMarkerResolution.isNewer(latestServerHomeMarker, lastKnown) ? latestServerHomeMarker : lastKnown);
						}
					}
				})
				.exec(getID());
	}

	private String applyServerHomeMarker(TimelineMarkers result){
		String serverId=result!=null && result.home!=null ? result.home.lastReadId : null;
		String lastKnown=getLastKnownHomeMarker();
		if(HomeMarkerResolution.isNewer(serverId, lastKnown)){
			if(HomeMarkerResolution.isNewer(serverId, latestServerHomeMarker)){
				latestServerHomeMarker=serverId;
				E.post(new HomeMarkerUpdatedEvent(getID(), serverId));
			}
			return serverId;
		}
		return lastKnown;
	}

	/**
	 * MAMMUT: audit R3 F7 — pure marker resolution: the server's last-read id wins,
	 * a moved-back server marker is clamped to the locally known one, and an absent
	 * marker falls back to the local marker or the "0" sentinel (older than any real
	 * snowflake id, so compare(id, "0") > 0 counts everything unread).
	 */
	public static class MarkerResolution{
		public static String resolve(String serverLastReadId, String lastKnown){
			boolean serverValid=serverLastReadId!=null && !serverLastReadId.isEmpty();
			if(serverValid){
				if(lastKnown!=null && ObjectIdComparator.INSTANCE.compare(serverLastReadId, lastKnown)<0)
					return lastKnown;
				return serverLastReadId;
			}
			return lastKnown!=null ? lastKnown : "0";
		}
	}

	public static class HomeMarkerResolution{
		public enum Action{
			NONE,
			SCROLL_TO_INDEX,
			FETCH_MARKER_WINDOW
		}

		public static final class Result{
			public final Action action;
			public final int targetIndex;
			public final String markerId;

			public Result(Action action, int targetIndex, String markerId){
				this.action=action;
				this.targetIndex=targetIndex;
				this.markerId=markerId;
			}
		}

		public static boolean isNewer(String candidateId, String currentId){
			if(candidateId==null || candidateId.isEmpty())
				return false;
			if(currentId==null || currentId.isEmpty())
				return true;
			return ObjectIdComparator.INSTANCE.compare(candidateId, currentId)>0;
		}

		public static Result resolve(String serverMarkerId, String localTopPostId, List<String> loadedPostIds){
			return resolve(serverMarkerId, localTopPostId, loadedPostIds, null);
		}

		public static Result resolve(String serverMarkerId, String localTopPostId, List<String> loadedPostIds, List<Boolean> hasGapAfter){
			if(!isNewer(serverMarkerId, localTopPostId))
				return new Result(Action.NONE, -1, serverMarkerId);
			if(loadedPostIds==null || loadedPostIds.isEmpty())
				return new Result(Action.FETCH_MARKER_WINDOW, -1, serverMarkerId);

			String newestId=null;
			for(String id:loadedPostIds){
				if(id!=null && !id.isEmpty()){
					newestId=id;
					break;
				}
			}
			if(newestId==null)
				return new Result(Action.FETCH_MARKER_WINDOW, -1, serverMarkerId);

			if(ObjectIdComparator.INSTANCE.compare(serverMarkerId, newestId)>0)
				return new Result(Action.FETCH_MARKER_WINDOW, -1, serverMarkerId);

			int prevValidIndex=-1;
			for(int i=0; i<loadedPostIds.size(); i++){
				String id=loadedPostIds.get(i);
				if(id==null || id.isEmpty())
					continue;
				int cmp=ObjectIdComparator.INSTANCE.compare(id, serverMarkerId);
				if(cmp==0)
					return new Result(Action.SCROLL_TO_INDEX, i, serverMarkerId);
				if(cmp<0){
					if(prevValidIndex>=0 && hasGapAfter!=null && prevValidIndex<hasGapAfter.size() && Boolean.TRUE.equals(hasGapAfter.get(prevValidIndex)))
						return new Result(Action.FETCH_MARKER_WINDOW, -1, serverMarkerId);
					return new Result(Action.SCROLL_TO_INDEX, i, serverMarkerId);
				}
				prevValidIndex=i;
			}

			return new Result(Action.FETCH_MARKER_WINDOW, -1, serverMarkerId);
		}
	}

	public String getLatestServerHomeMarker(){
		return latestServerHomeMarker;
	}

	public String getLastKnownHomeMarker(){
		return getRawLocalPreferences().getString("homeMarker", null);
	}

	public void setHomeMarker(String id){
		if(HomeMarkerResolution.isNewer(id, latestServerHomeMarker)){
			latestServerHomeMarker=id;
		}
		if(!HomeMarkerResolution.isNewer(id, getLastKnownHomeMarker()))
			return;
		getRawLocalPreferences().edit().putString("homeMarker", id).apply();
	}

	public String getLastKnownNotificationsMarker(){
		return getRawLocalPreferences().getString("notificationsMarker", null);
	}

	public void setNotificationsMarker(String id, boolean clearUnread){
		getRawLocalPreferences().edit().putString("notificationsMarker", id).apply();
		E.post(new NotificationsMarkerUpdatedEvent(getID(), id, clearUnread));
	}

	public void logOut(Activity activity, Runnable onDone){
		new RevokeOauthToken(app.clientId, app.clientSecret, token.accessToken)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Object result){
						AccountSessionManager.getInstance().removeAccount(getID());
						onDone.run();
					}

					@Override
					public void onError(ErrorResponse error){
						AccountSessionManager.getInstance().removeAccount(getID());
						onDone.run();
					}
				})
				.wrapProgress(activity, R.string.loading, false)
				.exec(getID());
	}

	public void savePreferencesLater(){
		preferencesNeedSaving=true;
	}

	public void savePreferencesIfPending(){
		if(preferencesNeedSaving){
			boolean indexable=self!=null && self.source!=null && self.source.indexable;
			boolean discoverable=self!=null && self.discoverable;
			Instance inst=getInstanceInfo();
			boolean includeSpoilerField=inst!=null && inst.supportsDefaultSpoilerField();
			new UpdateAccountCredentialsPreferences(preferences, null, discoverable, indexable, includeSpoilerField)
					.setCallback(new Callback<>(){
						@Override
						public void onSuccess(Account result){
							preferencesNeedSaving=false;
							self=result;
							AccountSessionManager.getInstance().updateAccountInfo(getID(), self);
						}

						@Override
						public void onError(ErrorResponse error){
							Log.e(TAG, "failed to save preferences: "+error);
						}
					})
					.exec(getID());
		}
	}

	public synchronized AccountLocalPreferences getLocalPreferences(){
		if(localPreferences==null)
			localPreferences=new AccountLocalPreferences(getRawLocalPreferences(), this);
		return localPreferences;
	}

	public void filterStatuses(List<Status> statuses, FilterContext context){
		filterStatusContainingObjects(statuses, Function.identity(), context);
	}

	public <T> void filterStatusContainingObjects(List<T> objects, Function<T, Status> extractor, FilterContext context){
		if(!getLocalPreferences().serverSideFiltersSupported){
			for(T obj:objects){
				Status s=extractor.apply(obj);
				if(s!=null && (s.filtered!=null || (s.reblog!=null && s.reblog.filtered!=null))){
					getLocalPreferences().serverSideFiltersSupported=true;
					getLocalPreferences().save();
					break;
				}
			}
		}
		if(getLocalPreferences().serverSideFiltersSupported){
			// Even with server-side filters, clients are expected to remove statuses that match a filter that hides them
			objects.removeIf(o->shouldHideStatus(extractor.apply(o)));
			return;
		}
		if(wordFilters==null || context==null)
			return;
		objects.removeIf(o->{
			Status s=extractor.apply(o);
			if(s==null)
				return false;
			for(LegacyFilter filter:wordFilters){
				if(filter.context!=null && filter.context.contains(context) && filter.matches(s) && filter.isActive())
					return true;
			}
			return false;
		});
	}

	public static boolean shouldHideStatus(Status s){
		if(s==null)
			return false;
		if(hasActiveHideFilter(s.filtered))
			return true;
		return s.reblog!=null && hasActiveHideFilter(s.reblog.filtered);
	}

	private static boolean hasActiveHideFilter(List<FilterResult> results){
		if(results==null)
			return false;
		for(FilterResult filter:results){
			if(filter!=null && filter.filter!=null && filter.filter.isActive() && filter.filter.filterAction==FilterAction.HIDE)
				return true;
		}
		return false;
	}

	// MOSHIDON: there might be a bunch of crashes if I don't put this back here
	public Optional<Instance> getInstance() {
		return Optional.ofNullable(AccountSessionManager.getInstance().getInstanceInfo(domain));
	}

	// MOSHIDON: some weird methods we have ain't we
	public Uri getInstanceUri() {
		return new Uri.Builder()
				.scheme("https")
				.authority(getInstance().map(i -> i.normalizedUri).orElse(domain))
				.build();
	}

	// MOSHIDON: remove interactions:
	public StatusInteractionController getRemoteStatusInteractionController(){
		if(remoteStatusInteractionController==null)
			remoteStatusInteractionController=new StatusInteractionController(getID(), false);
		return remoteStatusInteractionController;
	}

	public void updateAccountInfo(){
		AccountSessionManager.getInstance().updateSessionLocalInfo(this);
	}

	public boolean isNotificationsMentionsOnly(){
		return getRawLocalPreferences().getBoolean("notificationsMentionsOnly", false);
	}

	public void setNotificationsMentionsOnly(boolean mentionsOnly){
		getRawLocalPreferences().edit().putBoolean("notificationsMentionsOnly", mentionsOnly).apply();
	}

	public boolean isEligibleForDonations(){
		return ("mastodon.social".equalsIgnoreCase(domain) || "mastodon.online".equalsIgnoreCase(domain)) && self.createdAt.isBefore(Instant.now().minus(MIN_DAYS_ACCOUNT_AGE_FOR_DONATIONS, ChronoUnit.DAYS));
	}

	public int getDonationSeed(){
		return Math.abs(getFullUsername().hashCode())%100;
	}

	public Instance getInstanceInfo(){
		return AccountSessionManager.getInstance().getInstanceInfo(domain);
	}

	public boolean hasPushCredentials(){
		return pushAccountID!=null && pushAuthKey!=null && pushPrivateKey!=null && pushPublicKey!=null;
	}

	public boolean canAccessLocalTimeline(){
		if(self.source!=null && self.source.role!=null && ((self.source.role.permissions & Role.PERMISSION_VIEW_LIVE_AND_TOPIC_FEEDS)!=0 || (self.source.role.permissions & Role.PERMISSION_ADMINISTRATOR)!=0))
			return true;
		Instance instance=getInstanceInfo();
		return instance==null || instance.configuration==null || instance.configuration.timelineAccess==null
				|| instance.configuration.timelineAccess.liveFeeds==null || instance.configuration.timelineAccess.liveFeeds.local!=Instance.TimelineAccessValue.DISABLED;
	}

	/**
	 * Returns this account's cached set of followed hashtag names (normalized lowercase,
	 * without leading '#'). Loaded lazily from local preferences so cached timelines can
	 * render followed-hashtag indicators immediately on cold start.
	 */
	public Set<String> getFollowedHashtags(){
		if(followedHashtags==null){
			Set<String> stored=getRawLocalPreferences().getStringSet("followedHashtags", null);
			HashSet<String> loaded=new HashSet<>();
			if(stored!=null){
				for(String raw:stored){
					String norm=TimelineReasonResolver.normalizeTagName(raw);
					if(norm!=null)
						loaded.add(norm);
				}
			}
			followedHashtags=loaded;
		}
		return Collections.unmodifiableSet(followedHashtags);
	}

	public void refreshFollowedHashtagsIfNeeded(){
		long now=System.currentTimeMillis();
		if(followedHashtagsLoading)
			return;
		if(followedHashtagsLastUpdated>0 && now-followedHashtagsLastUpdated<FOLLOWED_HASHTAGS_REFRESH_INTERVAL_MS)
			return;
		refreshFollowedHashtags();
	}

	public void refreshFollowedHashtags(){
		if(followedHashtagsLoading)
			return;
		followedHashtagsLoading=true;
		loadFollowedHashtagsPage(null, new HashSet<>(), 0);
	}

	private void loadFollowedHashtagsPage(String maxID, Set<String> collected, int pageCount){
		new GetFollowedTags(maxID, 200)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(HeaderPaginationList<Hashtag> result){
						if(result!=null){
							for(Hashtag tag:result){
								if(tag==null)
									continue;
								String norm=TimelineReasonResolver.normalizeTagName(tag.name);
								if(norm!=null)
									collected.add(norm);
							}
						}
						String nextMaxID=result!=null ? result.getNextPageMaxID() : null;
						if(nextMaxID!=null && !nextMaxID.equals(maxID) && pageCount+1<FOLLOWED_HASHTAGS_MAX_PAGES){
							loadFollowedHashtagsPage(nextMaxID, collected, pageCount+1);
							return;
						}
						followedHashtagsLoading=false;
						followedHashtagsLastUpdated=System.currentTimeMillis();
						replaceFollowedHashtags(collected);
					}

					@Override
					public void onError(ErrorResponse error){
						followedHashtagsLoading=false;
					}
				})
				.exec(getID());
	}

	public void updateFollowedHashtagsFromServer(HeaderPaginationList<Hashtag> page){
		if(page==null || page.getNextPageMaxID()!=null)
			return;
		HashSet<String> collected=new HashSet<>();
		for(Hashtag tag:page){
			if(tag==null)
				continue;
			String norm=TimelineReasonResolver.normalizeTagName(tag.name);
			if(norm!=null)
				collected.add(norm);
		}
		followedHashtagsLastUpdated=System.currentTimeMillis();
		replaceFollowedHashtags(collected);
	}

	public void updateFollowedHashtag(String tagName, boolean followed){
		String norm=TimelineReasonResolver.normalizeTagName(tagName);
		if(norm==null)
			return;
		getFollowedHashtags();
		boolean changed=followed ? followedHashtags.add(norm) : followedHashtags.remove(norm);
		if(changed){
			getRawLocalPreferences().edit().putStringSet("followedHashtags", new HashSet<>(followedHashtags)).apply();
			E.post(new FollowedHashtagsUpdatedEvent(getID()));
		}
	}

	private void replaceFollowedHashtags(Set<String> updated){
		getFollowedHashtags();
		boolean changed=!followedHashtags.equals(updated);
		followedHashtags=new HashSet<>(updated);
		if(changed){
			getRawLocalPreferences().edit().putStringSet("followedHashtags", new HashSet<>(followedHashtags)).apply();
			E.post(new FollowedHashtagsUpdatedEvent(getID()));
		}
	}
}
