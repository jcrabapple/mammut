package org.joinmastodon.android.fragments.settings;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.model.ContentType;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.Snackbar;
import org.joinmastodon.android.ui.UpdateDialogController;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.updater.GithubSelfUpdater;
import org.joinmastodon.android.updater.UpdatePromptPolicy;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import androidx.recyclerview.widget.RecyclerView;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;

import me.grishka.appkit.imageloader.ImageCache;
import me.grishka.appkit.imageloader.disklrucache.DiskLruCache;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;
import me.grishka.appkit.utils.V;

public class SettingsAboutAppFragment extends BaseSettingsFragment<Void>{
	private ListItem<Void> checkUpdatesItem;
	private CheckableListItem<Void> autoCheckUpdatesItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(getString(R.string.about_app, getString(R.string.app_name)));
		java.util.ArrayList<ListItem<Void>> listItems=new java.util.ArrayList<>();
		if(GithubSelfUpdater.needSelfUpdating()){
			checkUpdatesItem=new ListItem<>(getString(R.string.update_check_for_updates), getUpdateItemSubtitle(), R.drawable.ic_apk_install_24px, this::onCheckUpdatesClick, null);
			autoCheckUpdatesItem=new CheckableListItem<>(R.string.update_auto_check, R.string.update_auto_check_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.autoCheckUpdates, i->{
				autoCheckUpdatesItem.toggle();
				GlobalUserPreferences.autoCheckUpdates=autoCheckUpdatesItem.checked;
				GlobalUserPreferences.save();
				rebindItem(autoCheckUpdatesItem);
			});
			listItems.add(checkUpdatesItem);
			listItems.add(autoCheckUpdatesItem);
			E.register(this);
		}
		listItems.add(new ListItem<>(R.string.settings_contribute, 0, i->UiUtils.launchWebBrowser(getActivity(), getString(R.string.mo_repo_url))));
		listItems.add(new ListItem<>(R.string.settings_privacy_policy, 0, i->UiUtils.launchWebBrowser(getActivity(), getString(R.string.privacy_policy_url))));
		onDataLoaded(listItems);
	}

	@Override
	public void onDestroy(){
		if(GithubSelfUpdater.needSelfUpdating()){
			try{
				E.unregister(this);
			}catch(IllegalArgumentException ignored){
			}
		}
		super.onDestroy();
	}

	@Subscribe
	public void onSelfUpdateStateChanged(SelfUpdateStateChangedEvent ev){
		if(checkUpdatesItem!=null && getActivity()!=null){
			checkUpdatesItem.subtitle=getUpdateItemSubtitle();
			rebindItem(checkUpdatesItem);
		}
	}

	private String getUpdateItemSubtitle(){
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		if(updater==null)
			return getString(R.string.app_update_version, BuildConfig.VERSION_NAME);
		GithubSelfUpdater.UpdateState state=updater.getState();
		GithubSelfUpdater.UpdateInfo info=updater.getUpdateInfo();
		if(state==GithubSelfUpdater.UpdateState.CHECKING)
			return getString(R.string.update_checking);
		if(info!=null && state==GithubSelfUpdater.UpdateState.DOWNLOADED)
			return getString(R.string.update_ready_header, info.version);
		if(info!=null && UpdatePromptPolicy.hasActionableUpdate(state))
			return getString(R.string.update_available_header, info.version);
		return getString(R.string.app_update_version, BuildConfig.VERSION_NAME);
	}

	private void onCheckUpdatesClick(ListItem<?> item){
		GithubSelfUpdater updater=GithubSelfUpdater.getInstance();
		Activity activity=getActivity();
		if(updater==null || activity==null)
			return;
		if(updater.getUpdateInfo()!=null && UpdatePromptPolicy.hasActionableUpdate(updater.getState())){
			UpdateDialogController.show(activity);
			return;
		}
		updater.checkForUpdatesNow((result, info, errorMessage)->{
			Activity a=getActivity();
			if(a==null || a.isFinishing() || a.isDestroyed())
				return;
			if(checkUpdatesItem!=null){
				checkUpdatesItem.subtitle=getUpdateItemSubtitle();
				rebindItem(checkUpdatesItem);
			}
			if(result==GithubSelfUpdater.CheckResult.UPDATE_AVAILABLE && info!=null){
				UpdateDialogController.show(a);
			}else if(result==GithubSelfUpdater.CheckResult.UP_TO_DATE){
				Snackbar.showMessage(a, getString(R.string.update_up_to_date, BuildConfig.VERSION_NAME), Snackbar.DURATION_SHORT);
			}else if(errorMessage!=null){
				Snackbar.showMessage(a, errorMessage, Snackbar.DURATION_LONG);
			}
		});
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		MergeRecyclerAdapter adapter=new MergeRecyclerAdapter();
		adapter.addAdapter(super.getAdapter());

		TextView versionInfo=new TextView(getActivity());
		versionInfo.setSingleLine();
		versionInfo.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, V.dp(32)));
		versionInfo.setTextAppearance(R.style.m3_label_medium);
		versionInfo.setTextColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3Outline));
		versionInfo.setGravity(Gravity.CENTER);
		versionInfo.setText(getString(R.string.settings_app_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
		versionInfo.setOnClickListener(v->{
			getActivity().getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("", BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+")"));
			if(Build.VERSION.SDK_INT<=Build.VERSION_CODES.S_V2){
				new Snackbar.Builder(getActivity())
						.setText(R.string.app_version_copied)
						.show();
			}
		});
		adapter.addAdapter(new SingleViewRecyclerAdapter(versionInfo));

		return adapter;
	}

	// MAMMUT: audit R4 F2/S1.3 — read at most maxBytes so a hostile/malformed provider can't
	// make us buffer an unbounded document; over-cap input is an import failure
	static String readCapped(InputStream inputStream, int maxBytes) throws IOException{
		StringBuilder sb=new StringBuilder();
		char[] buffer=new char[4096];
		try(BufferedReader reader=new BufferedReader(new InputStreamReader(inputStream))){
			int total=0;
			int read;
			while((read=reader.read(buffer))!=-1){
				total+=read;
				if(total>maxBytes)
					throw new IOException("import document exceeds "+maxBytes+" bytes");
				sb.append(buffer, 0, read);
			}
		}
		return sb.toString();
	}

	// MAMMUT: account blocks keyed by the S1#3 composite (see SettingsSchema.accountBlockKey)
	static LinkedHashMap<String, Map<String, ?>> collectAccountPrefs(){
		LinkedHashMap<String, Map<String, ?>> accounts=new LinkedHashMap<>();
		for(AccountSession accountSession : AccountSessionManager.getInstance().getLoggedInAccounts()){
			accounts.put(SettingsSchema.accountBlockKey(accountSession.domain, accountSession.self.id), accountSession.getRawLocalPreferences().getAll());
		}
		return accounts;
	}

	// MAMMUT: the validator only emits Boolean/Integer/Long/Float/String, so the apply step
	// preserves int-vs-long storage exactly (the pre-fix importer squashed every long into
	// a truncated int, which is what broke catchUpLastAt round-trips)
	static boolean applyValidated(SharedPreferences.Editor editor, LinkedHashMap<String, Object> values){
		for(Map.Entry<String, Object> entry : values.entrySet()){
			String key=entry.getKey();
			Object value=entry.getValue();
			if(value instanceof Boolean b)
				editor.putBoolean(key, b);
			else if(value instanceof Integer i)
				editor.putInt(key, i);
			else if(value instanceof Long l)
				editor.putLong(key, l);
			else if(value instanceof Float f)
				editor.putFloat(key, f);
			else
				editor.putString(key, (String) value);
		}
		// Migrate older backups that only exported legacy showDividers without postDividerStyle
		if(values.containsKey("showDividers") && !values.containsKey("postDividerStyle") && values.get("showDividers") instanceof Boolean legacyShow){
			editor.putString("postDividerStyle", GlobalUserPreferences.resolvePostDividerStyle(null, legacyShow).name());
		}
		//explicitly immediately since the app will restarted soon after
		// and it may not have the time to write the values in the background
		return editor.commit();
	}

	// MAMMUT: audit R4 F2/S1.3 — import validation, extracted as a pure class for JVM tests.
	public static class SettingsImportException extends Exception{
		public SettingsImportException(String message){
			super(message);
		}
	}

	public enum PrefType{
		BOOLEAN, INT, LONG, FLOAT, STRING, ENUM
	}

	public static final class PrefRule{
		public final PrefType type;
		public final Class<? extends Enum<?>> enumType;
		public final long min, max;
		public final boolean hasMin, hasMax;

		private PrefRule(PrefType type, Class<? extends Enum<?>> enumType, long min, long max, boolean hasMin, boolean hasMax){
			this.type=type;
			this.enumType=enumType;
			this.min=min;
			this.max=max;
			this.hasMin=hasMin;
			this.hasMax=hasMax;
		}

		public static PrefRule bool(){
			return new PrefRule(PrefType.BOOLEAN, null, 0, 0, false, false);
		}

		public static PrefRule anInt(){
			return new PrefRule(PrefType.INT, null, 0, 0, false, false);
		}

		public static PrefRule anInt(long min, long max){
			return new PrefRule(PrefType.INT, null, min, max, true, true);
		}

		public static PrefRule aLong(){
			return new PrefRule(PrefType.LONG, null, 0, 0, false, false);
		}

		public static PrefRule aFloat(){
			return new PrefRule(PrefType.FLOAT, null, 0, 0, false, false);
		}

		public static PrefRule string(){
			return new PrefRule(PrefType.STRING, null, 0, 0, false, false);
		}

		public static PrefRule enumValue(Class<? extends Enum<?>> enumType){
			return new PrefRule(PrefType.ENUM, enumType, 0, 0, false, false);
		}
	}

	// MAMMUT: audit R4 F2/S1.3 — versioned schema allowlist for settings import. Every key
	// that import may write must be listed here with its expected type (plus enum membership
	// and range where applicable); anything else in the document is ignored.
	public static final class SettingsSchema{
		public static final int VERSION=1;
		public static final int MAX_IMPORT_BYTES=1024*1024;

		public static final Map<String, PrefRule> GLOBAL=buildGlobalSchema();
		public static final Map<String, PrefRule> ACCOUNT=buildAccountSchema();

		private SettingsSchema(){}

		private static Map<String, PrefRule> buildGlobalSchema(){
			LinkedHashMap<String, PrefRule> m=new LinkedHashMap<>();
			m.put("playGifs", PrefRule.bool());
			m.put("useCustomTabs", PrefRule.bool());
			m.put("theme", PrefRule.anInt(0, GlobalUserPreferences.ThemePreference.values().length-1));
			m.put("altTextReminders", PrefRule.bool());
			m.put("confirmUnfollow", PrefRule.bool());
			m.put("confirmBoost", PrefRule.bool());
			m.put("confirmDeletePost", PrefRule.bool());
			m.put("useDynamicColors", PrefRule.bool());
			m.put("interactionCounts", PrefRule.bool());
			m.put("emojiInNames", PrefRule.bool());
			m.put("showCWs", PrefRule.bool());
			m.put("hideSensitive", PrefRule.bool());
			m.put("loadNewPosts", PrefRule.bool());
			m.put("showNewPostsButton", PrefRule.bool());
			m.put("trueBlackTheme", PrefRule.bool());
			m.put("toolbarMarquee", PrefRule.bool());
			m.put("disableSwipe", PrefRule.bool());
			m.put("enableDeleteNotifications", PrefRule.bool());
			m.put("translateButtonOpenedOnly", PrefRule.bool());
			m.put("uniformNotificationIcon", PrefRule.bool());
			m.put("reduceMotion", PrefRule.bool());
			m.put("showAltIndicator", PrefRule.bool());
			m.put("showNoAltIndicator", PrefRule.bool());
			m.put("showInlineAltText", PrefRule.bool());
			m.put("enablePreReleases", PrefRule.bool());
			m.put("prefixReplies", PrefRule.enumValue(GlobalUserPreferences.PrefixRepliesMode.class));
			m.put("collapseLongPosts", PrefRule.bool());
			m.put("spectatorMode", PrefRule.bool());
			m.put("autoHideFab", PrefRule.bool());
			m.put("allowRemoteLoading", PrefRule.bool());
			m.put("autoRevealEqualSpoilers", PrefRule.enumValue(GlobalUserPreferences.AutoRevealMode.class));
			m.put("disableM3PillActiveIndicator", PrefRule.bool());
			m.put("displayPronounsInTimelines", PrefRule.bool());
			m.put("displayPronounsInThreads", PrefRule.bool());
			m.put("displayPronounsInUserListings", PrefRule.bool());
			m.put("overlayMedia", PrefRule.bool());
			m.put("showSuicideHelp", PrefRule.bool());
			m.put("underlinedLinks", PrefRule.bool());
			m.put("color", PrefRule.enumValue(AccountLocalPreferences.ColorPreference.class));
			m.put("likeIcon", PrefRule.bool());
			m.put("defaultToUnlistedReplies", PrefRule.bool());
			m.put("doubleTapToSwipe", PrefRule.bool());
			m.put("replyLineAboveHeader", PrefRule.bool());
			m.put("confirmBeforeReblog", PrefRule.bool());
			m.put("swapBookmarkWithBoostAction", PrefRule.bool());
			m.put("hapticFeedback", PrefRule.bool());
			m.put("mentionRebloggerAutomatically", PrefRule.bool());
			m.put("showDividers", PrefRule.bool());
			m.put("postDividerStyle", PrefRule.enumValue(GlobalUserPreferences.PostDividerStyle.class));
			m.put("postSpacing", PrefRule.enumValue(GlobalUserPreferences.PostSpacing.class));
			m.put("alternatingPostBackgrounds", PrefRule.bool());
			m.put("alternatingPostTintTone", PrefRule.enumValue(GlobalUserPreferences.AlternatingPostTintTone.class));
			m.put("alternatingPostTintOpacity", PrefRule.anInt(
					PostSeparationPolicy.MIN_ALTERNATING_TINT_OPACITY_PERCENT,
					PostSeparationPolicy.MAX_ALTERNATING_TINT_OPACITY_PERCENT
			));
			m.put("fullWidthPosts", PrefRule.bool());
			m.put("relocatePublishButton", PrefRule.bool());
			m.put("composeActionsAtBottom", PrefRule.bool());
			m.put("showPostsWithoutAlt", PrefRule.bool());
			m.put("showMediaPreview", PrefRule.bool());
			m.put("removeTrackingParams", PrefRule.bool());
			m.put("enhanceTextSize", PrefRule.bool());
			m.put("fontFamily", PrefRule.enumValue(GlobalUserPreferences.FontFamily.class));
			m.put("fabOnLeft", PrefRule.bool());
			m.put("fediScrobbleEnabled", PrefRule.bool());
			m.put("fediScrobbleShowOnPosts", PrefRule.bool());
			m.put("fediScrobbleOriginalPostsOnly", PrefRule.bool());
			m.put("fediScrobbleShowOnProfiles", PrefRule.bool());
			m.put("fediScrobbleShowArtwork", PrefRule.bool());
			m.put("fediScrobbleRequireVerified", PrefRule.bool());
			m.put("fediScrobbleFollowingOnly", PrefRule.bool());
			m.put("autoCheckUpdates", PrefRule.bool());
			m.put("topLinksEnabled", PrefRule.bool());
			m.put("topLinksWindowHours", PrefRule.anInt(12, 48));
			m.put("topLinksIncludeBoosts", PrefRule.bool());
			m.put("topLinksMultiSharerOnly", PrefRule.bool());
			// MAMMUT: Wave 2 S-M2 — libreTranslateApiKey, libreTranslateUrl, and translationService
			// are intentionally excluded from export and import so API secrets never leak into
			// shareable JSON files and imported files cannot silently redirect post translations.
			// Read-Later credentials, passwords, tokens, and endpoints (readLater*) and the
			// FediScrobble custom origin allowlist (fediScrobbleUrl) are also intentionally
			// excluded for the same security reason.
			m.put("perAccountMigrationDone", PrefRule.bool());
			return java.util.Collections.unmodifiableMap(m);
		}

		private static Map<String, PrefRule> buildAccountSchema(){
			LinkedHashMap<String, PrefRule> m=new LinkedHashMap<>();
			m.put("serverSideFilters", PrefRule.bool());
			m.put("showReplies", PrefRule.bool());
			m.put("showBoosts", PrefRule.bool());
			m.put("recentLanguages", PrefRule.string());
			m.put("bottomEncoding", PrefRule.bool());
			m.put("defaultContentType", PrefRule.enumValue(ContentType.class));
			m.put("contentTypesEnabled", PrefRule.bool());
			m.put("timelines", PrefRule.string());
			m.put("localOnlySupported", PrefRule.bool());
			m.put("glitchInstance", PrefRule.bool());
			m.put("publishButtonText", PrefRule.string());
			m.put("timelineReplyVisibility", PrefRule.string());
			m.put("keepOnlyLatestNotification", PrefRule.bool());
			m.put("emojiReactionsEnabled", PrefRule.bool());
			m.put("showEmojiReactions", PrefRule.enumValue(AccountLocalPreferences.ShowEmojiReactions.class));
			m.put("color", PrefRule.enumValue(AccountLocalPreferences.ColorPreference.class));
			m.put("recentCustomEmoji", PrefRule.string());
			m.put("notificationFilters", PrefRule.string());
			m.put("excludedNotificationTypes", PrefRule.string());
			m.put("catchUpLastAt", PrefRule.aLong());
			m.put("notificationsPauseTime", PrefRule.aLong());
			m.put("notificationsMarker", PrefRule.string());
			m.put("notificationsMentionsOnly", PrefRule.bool());
			m.put("notificationChannelsVersion", PrefRule.anInt(1, 1000));
			return java.util.Collections.unmodifiableMap(m);
		}

		// MAMMUT: audit S1#3 — account blocks are keyed by domain_id, never the bare numeric
		// self.id (which collides across instances)
		public static String accountBlockKey(String domain, String accountId){
			return domain+"_"+accountId;
		}

		// Composite key wins; the bare numeric self.id is still accepted so exports written by
		// older builds keep importing.
		public static JsonObject findAccountBlock(JsonObject root, String domain, String accountId){
			String composite=accountBlockKey(domain, accountId);
			if(root.has(composite) && root.get(composite).isJsonObject())
				return root.getAsJsonObject(composite);
			if(root.has(accountId) && root.get(accountId).isJsonObject())
				return root.getAsJsonObject(accountId);
			return null;
		}

		// MAMMUT: audit R4 F11 + Wave 2 S-M2 — filter exported maps through the explicit
		// allowlist schemas so secrets (e.g. libreTranslateApiKey, aiAltTextApiKey) and internal
		// keys are never written into shareable JSON backups.
		public static JsonObject buildExportDocument(String versionName, int versionCode, Map<String, ?> globalPrefs, LinkedHashMap<String, Map<String, ?>> accountPrefs){
			Gson exportGson=new Gson();
			JsonObject jsonObject=new JsonObject();
			jsonObject.addProperty("schemaVersion", VERSION);
			jsonObject.addProperty("versionName", versionName);
			jsonObject.addProperty("versionCode", versionCode);
			jsonObject.add("GlobalUserPreferences", exportGson.toJsonTree(filterBySchema(globalPrefs, GLOBAL)));
			for(Map.Entry<String, Map<String, ?>> account : accountPrefs.entrySet()){
				jsonObject.add(account.getKey(), exportGson.toJsonTree(filterBySchema(account.getValue(), ACCOUNT)));
			}
			return jsonObject;
		}

		private static LinkedHashMap<String, Object> filterBySchema(Map<String, ?> source, Map<String, PrefRule> schema){
			LinkedHashMap<String, Object> out=new LinkedHashMap<>();
			if(source==null)
				return out;
			for(Map.Entry<String, ?> entry : source.entrySet()){
				if(schema.containsKey(entry.getKey()) && entry.getValue()!=null)
					out.put(entry.getKey(), entry.getValue());
			}
			return out;
		}
	}

	// MAMMUT: audit R4 F2/S1.3 — pure validator: converts an untyped JSON-decoded map into
	// exactly-typed preference values, rejecting (before any write) arrays, wrong types,
	// unknown enum names, and out-of-range numbers.
	public static class SettingsImportValidator{
		private SettingsImportValidator(){}

		public static LinkedHashMap<String, Object> validate(Map<String, ?> values, Map<String, PrefRule> schema) throws SettingsImportException{
			if(values==null)
				throw new SettingsImportException("missing preferences object");
			LinkedHashMap<String, Object> out=new LinkedHashMap<>();
			for(Map.Entry<String, ?> entry : values.entrySet()){
				String key=entry.getKey();
				Object value=entry.getValue();
				PrefRule rule=schema.get(key);
				if(rule==null)
					continue; // unknown keys are ignored so older/newer exports stay importable
				if(value==null)
					continue;
				if(value instanceof List || value instanceof Map)
					throw new SettingsImportException(key+": arrays and objects are not allowed");
				switch(rule.type){
					case BOOLEAN -> {
						if(value instanceof Boolean b) out.put(key, b);
						else throw new SettingsImportException(key+": expected boolean");
					}
					case INT -> {
						long v=integralValue(key, value);
						if(v<Integer.MIN_VALUE || v>Integer.MAX_VALUE)
							throw new SettingsImportException(key+": out of int range");
						if(rule.hasMin && v<rule.min)
							throw new SettingsImportException(key+": below minimum "+rule.min);
						if(rule.hasMax && v>rule.max)
							throw new SettingsImportException(key+": above maximum "+rule.max);
						out.put(key, (int) v);
					}
					case LONG -> {
						out.put(key, integralValue(key, value));
					}
					case FLOAT -> {
						if(value instanceof Double d) out.put(key, d.floatValue());
						else if(value instanceof Float f) out.put(key, f);
						else throw new SettingsImportException(key+": expected number");
					}
					case STRING -> {
						if(value instanceof String s) out.put(key, s);
						else throw new SettingsImportException(key+": expected string");
					}
					case ENUM -> {
						if(!(value instanceof String s))
							throw new SettingsImportException(key+": expected enum name");
						try{
							Enum.valueOf((Class) rule.enumType, s);
						}catch(IllegalArgumentException ex){
							throw new SettingsImportException(key+": unknown enum value "+s);
						}
						out.put(key, s);
					}
				}
			}
			return out;
		}

		private static long integralValue(String key, Object value) throws SettingsImportException{
			if(value instanceof Long l) return l;
			if(value instanceof Integer i) return i;
			throw new SettingsImportException(key+": expected integer");
		}
	}
}
