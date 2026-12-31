package org.joinmastodon.android;

import static org.joinmastodon.android.api.MastodonAPIController.gson;
import static org.joinmastodon.android.api.session.AccountLocalPreferences.ColorPreference.MAMMUT;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.JsonSyntaxException;

import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy;

import java.lang.reflect.Type;

public class GlobalUserPreferences{
	public static boolean playGifs;
	public static boolean useCustomTabs;
	public static boolean altTextReminders, confirmUnfollow, confirmBoost, confirmDeletePost;
	public static ThemePreference theme=ThemePreference.AUTO;
	public static boolean useDynamicColors;
	public static boolean showInteractionCounts;
	public static boolean customEmojiInNames;
	public static boolean showCWs;
	public static boolean hideSensitiveMedia;

	// MOSHIDON:
	public static boolean trueBlackTheme;
	public static boolean loadNewPosts;
	public static boolean showNewPostsButton;
	public static boolean toolbarMarquee;
	public static boolean disableSwipe;
	public static boolean enableDeleteNotifications;
	public static boolean translateButtonOpenedOnly;
	public static boolean uniformNotificationIcon;
	public static boolean reduceMotion;
	public static boolean showAltIndicator;
	public static boolean showNoAltIndicator;
	// MAMMUT: G14 — inline image descriptions ("The Caption Track")
	public static boolean showInlineAltText;
	public static boolean enablePreReleases;
	public static PrefixRepliesMode prefixReplies;
	public static boolean collapseLongPosts;
	public static boolean spectatorMode;
	public static boolean autoHideFab;
	public static boolean allowRemoteLoading;
	public static AutoRevealMode autoRevealEqualSpoilers;
	public static boolean disableM3PillActiveIndicator;
	public static boolean displayPronounsInTimelines, displayPronounsInThreads, displayPronounsInUserListings;
	public static boolean overlayMedia;
	public static boolean showSuicideHelp;
	public static boolean underlinedLinks;
	public static AccountLocalPreferences.ColorPreference color;
	public static boolean likeIcon;
	public static boolean showDividers;
	// MAMMUT: accessibility post separation controls (postDividerStyle supersedes showDividers)
	public static PostDividerStyle postDividerStyle=PostDividerStyle.NONE;
	public static PostSpacing postSpacing=PostSpacing.DEFAULT;
	public static boolean alternatingPostBackgrounds;
	public static AlternatingPostTintTone alternatingPostTintTone=AlternatingPostTintTone.NEUTRAL;
	public static int alternatingPostTintOpacity=PostSeparationPolicy.DEFAULT_ALTERNATING_TINT_OPACITY_PERCENT;
	/** MAMMUT: post content spans the timeline's full width instead of starting after the avatar column. */
	public static boolean fullWidthPosts;
	public static boolean relocatePublishButton;
	// MAMMUT: opt-in bottom bar placement for composer publish & schedule buttons
	public static boolean composeActionsAtBottom;
	public static boolean defaultToUnlistedReplies;
	public static boolean doubleTapToSwipe;
	public static boolean confirmBeforeReblog;
	public static boolean hapticFeedback;
	public static boolean replyLineAboveHeader;
	public static boolean swapBookmarkWithBoostAction;
	public static boolean mentionRebloggerAutomatically;
	public static boolean showPostsWithoutAlt;
	public static boolean showMediaPreview;
	public static boolean removeTrackingParams;
	public static boolean enhanceTextSize;
	// MAMMUT: FONT-SPEC §3 — typeface selection, stored by name like the theme preference
	public static FontFamily fontFamily=FontFamily.SYSTEM;
	// MAMMUT: opt-in left placement for the navigation FAB (default right)
	public static boolean fabOnLeft;
	// MAMMUT: universal translation — a configurable LibreTranslate endpoint used as a
	// fallback when the instance has no built-in translator (empty = fallback disabled)
	public static String libreTranslateUrl="";
	public static String libreTranslateApiKey="";
	// MAMMUT: which translation fallback to use — the built-in Mammut Translate service
	// (default, works out of the box), a user-configured LibreTranslate instance, or none
	public static TranslationService translationService=TranslationService.MAMMUT;
	// MAMMUT: OpenAI-compatible AI alt text generation configuration (excluded from settings export)
	public static String aiAltTextApiUrl="";
	public static String aiAltTextApiKey="";
	public static String aiAltTextModel="";
	public static AltTextPromptStyle aiAltTextPromptStyle=AltTextPromptStyle.DEFAULT;
	public static String aiAltTextCustomPrompt="";
	// MAMMUT: FediScrobble profile & post listening pills
	public static boolean fediScrobbleEnabled=true;
	public static boolean fediScrobbleShowOnPosts=true;
	public static boolean fediScrobbleOriginalPostsOnly=false;
	public static boolean fediScrobbleShowOnProfiles=true;
	public static boolean fediScrobbleShowArtwork=true;
	public static boolean fediScrobbleRequireVerified=false;
	public static boolean fediScrobbleFollowingOnly=true;
	public static String fediScrobbleUrl="";
	// MAMMUT: automatic GitHub release update check
	public static boolean autoCheckUpdates=true;
	// MAMMUT: opt-in client-side Top Links in Home digest
	public static boolean topLinksEnabled=false;
	public static int topLinksWindowHours=24;
	public static boolean topLinksIncludeBoosts=true;
	public static boolean topLinksMultiSharerOnly=false;
	// MAMMUT: opt-in one-tap Read-Later integration (excluded from settings export)
	public static ReadLaterService readLaterService=ReadLaterService.OFF;
	public static String readLaterServerUrl="";
	public static String readLaterApiToken="";
	public static String readLaterWallabagClientId="";
	public static String readLaterWallabagClientSecret="";
	public static String readLaterWallabagUsername="";
	public static String readLaterWallabagPassword="";
	public static String readLaterDefaultTags="";
	public static boolean readLaterShowCardButton=true;
	public static boolean readLaterAlsoBookmark=false;
	public static boolean readLaterTrustUserCerts=false;
	public static String readLaterTrustedCertHost="";
	public static String readLaterTrustedCertSha256="";

	// MOSHIDON: we changed this to public, because otherwise we can't export the settings
	public static SharedPreferences getPrefs(){
		return MastodonApp.context.getSharedPreferences("global", Context.MODE_PRIVATE);
	}

	private static SharedPreferences getPreReplyPrefs(){
		return MastodonApp.context.getSharedPreferences("pre_reply_sheets", Context.MODE_PRIVATE);
	}

	public static void load(){
		SharedPreferences prefs=getPrefs();
		playGifs=prefs.getBoolean("playGifs", true);
		useCustomTabs=prefs.getBoolean("useCustomTabs", true);
		altTextReminders=prefs.getBoolean("altTextReminders", false);
		confirmUnfollow=prefs.getBoolean("confirmUnfollow", false);
		confirmBoost=prefs.getBoolean("confirmBoost", false);
		confirmDeletePost=prefs.getBoolean("confirmDeletePost", true);
		// MAMMUT: audit R4 F2/S1.3 — a corrupt ordinal (e.g. from a malformed import) must
		// fall back to AUTO, not throw ArrayIndexOutOfBoundsException on every startup
		theme=ThemePreference.values()[ordinalOr(intOr(prefs, "theme", 0), ThemePreference.values().length)];
		useDynamicColors=prefs.getBoolean("useDynamicColors", true);
		showInteractionCounts=prefs.getBoolean("interactionCounts", true);
		customEmojiInNames=prefs.getBoolean("emojiInNames", true);
		showCWs=prefs.getBoolean("showCWs", true);
		hideSensitiveMedia=prefs.getBoolean("hideSensitive", true);

		// MOSHIDON
		trueBlackTheme=prefs.getBoolean("trueBlackTheme", false);
		loadNewPosts=prefs.getBoolean("loadNewPosts", true);
		showNewPostsButton=prefs.getBoolean("showNewPostsButton", true);
		toolbarMarquee=prefs.getBoolean("toolbarMarquee", true);
		disableSwipe=prefs.getBoolean("disableSwipe", false);
		enableDeleteNotifications=prefs.getBoolean("enableDeleteNotifications", false);
		translateButtonOpenedOnly=prefs.getBoolean("translateButtonOpenedOnly", false);
		uniformNotificationIcon=prefs.getBoolean("uniformNotificationIcon", false);
		reduceMotion=prefs.getBoolean("reduceMotion", false);
		showAltIndicator=prefs.getBoolean("showAltIndicator", true);
		showNoAltIndicator=prefs.getBoolean("showNoAltIndicator", true);
		// MAMMUT: G14 — inline image descriptions ("The Caption Track")
		showInlineAltText=prefs.getBoolean("showInlineAltText", false);
		enablePreReleases=prefs.getBoolean("enablePreReleases", false);
		prefixReplies=enumOr(PrefixRepliesMode.class, prefs.getString("prefixReplies", null), PrefixRepliesMode.NEVER);
		collapseLongPosts=prefs.getBoolean("collapseLongPosts", true);
		spectatorMode=prefs.getBoolean("spectatorMode", false);
		autoHideFab=prefs.getBoolean("autoHideFab", true);
		allowRemoteLoading=prefs.getBoolean("allowRemoteLoading", true);
		autoRevealEqualSpoilers=enumOr(AutoRevealMode.class, prefs.getString("autoRevealEqualSpoilers", null), AutoRevealMode.THREADS);
		disableM3PillActiveIndicator=prefs.getBoolean("disableM3PillActiveIndicator", false);
		displayPronounsInTimelines=prefs.getBoolean("displayPronounsInTimelines", true);
		displayPronounsInThreads=prefs.getBoolean("displayPronounsInThreads", true);
		displayPronounsInUserListings=prefs.getBoolean("displayPronounsInUserListings", true);
		overlayMedia=prefs.getBoolean("overlayMedia", false);
		showSuicideHelp=prefs.getBoolean("showSuicideHelp", true);
		underlinedLinks=prefs.getBoolean("underlinedLinks", true);
		color=enumOr(AccountLocalPreferences.ColorPreference.class, prefs.getString("color", null), MAMMUT);
		likeIcon=prefs.getBoolean("likeIcon", false);
		uniformNotificationIcon=prefs.getBoolean("uniformNotificationIcon", false);
		showDividers =prefs.getBoolean("showDividers", false);
		postDividerStyle=resolvePostDividerStyle(prefs.getString("postDividerStyle", null), showDividers);
		showDividers=postDividerStyle!=PostDividerStyle.NONE;
		postSpacing=enumOr(PostSpacing.class, prefs.getString("postSpacing", null), PostSpacing.DEFAULT);
		alternatingPostBackgrounds=prefs.getBoolean("alternatingPostBackgrounds", false);
		alternatingPostTintTone=enumOr(AlternatingPostTintTone.class, prefs.getString("alternatingPostTintTone", null), AlternatingPostTintTone.NEUTRAL);
		alternatingPostTintOpacity=PostSeparationPolicy.normalizeAlternatingTintOpacity(
				intOr(prefs, "alternatingPostTintOpacity", PostSeparationPolicy.DEFAULT_ALTERNATING_TINT_OPACITY_PERCENT)
		);
		fullWidthPosts=prefs.getBoolean("fullWidthPosts", false);
		relocatePublishButton=prefs.getBoolean("relocatePublishButton", true);
		composeActionsAtBottom=prefs.getBoolean("composeActionsAtBottom", false);
		defaultToUnlistedReplies=prefs.getBoolean("defaultToUnlistedReplies", false);
		doubleTapToSwipe =prefs.getBoolean("doubleTapToSwipe", true);
		replyLineAboveHeader=prefs.getBoolean("replyLineAboveHeader", true);
		confirmBeforeReblog=prefs.getBoolean("confirmBeforeReblog", false);
		hapticFeedback=prefs.getBoolean("hapticFeedback", true);
		swapBookmarkWithBoostAction=prefs.getBoolean("swapBookmarkWithBoostAction", false);
		mentionRebloggerAutomatically=prefs.getBoolean("mentionRebloggerAutomatically", false);
		showPostsWithoutAlt=prefs.getBoolean("showPostsWithoutAlt", true);
		showMediaPreview=prefs.getBoolean("showMediaPreview", true);
		removeTrackingParams=prefs.getBoolean("removeTrackingParams", true);
		enhanceTextSize=prefs.getBoolean("enhanceTextSize", false);
		try{
			fontFamily=enumOr(FontFamily.class, prefs.getString("fontFamily", null), FontFamily.SYSTEM);
		}catch(IllegalArgumentException e){
			fontFamily=FontFamily.SYSTEM;
		}
		fabOnLeft=prefs.getBoolean("fabOnLeft", false);
		libreTranslateUrl=prefs.getString("libreTranslateUrl", "");
		libreTranslateApiKey=prefs.getString("libreTranslateApiKey", "");
		translationService=enumOr(TranslationService.class, prefs.getString("translationService", null), TranslationService.MAMMUT);
		aiAltTextApiUrl=prefs.getString("aiAltTextApiUrl", "");
		aiAltTextApiKey=prefs.getString("aiAltTextApiKey", "");
		aiAltTextModel=prefs.getString("aiAltTextModel", "");
		aiAltTextPromptStyle=enumOr(AltTextPromptStyle.class, prefs.getString("aiAltTextPromptStyle", null), AltTextPromptStyle.DEFAULT);
		aiAltTextCustomPrompt=prefs.getString("aiAltTextCustomPrompt", "");
		fediScrobbleEnabled=prefs.getBoolean("fediScrobbleEnabled", true);
		fediScrobbleShowOnPosts=prefs.getBoolean("fediScrobbleShowOnPosts", true);
		fediScrobbleOriginalPostsOnly=prefs.getBoolean("fediScrobbleOriginalPostsOnly", false);
		fediScrobbleShowOnProfiles=prefs.getBoolean("fediScrobbleShowOnProfiles", true);
		fediScrobbleShowArtwork=prefs.getBoolean("fediScrobbleShowArtwork", true);
		fediScrobbleRequireVerified=prefs.getBoolean("fediScrobbleRequireVerified", false);
		fediScrobbleFollowingOnly=prefs.getBoolean("fediScrobbleFollowingOnly", true);
		fediScrobbleUrl=prefs.getString("fediScrobbleUrl", "");
		autoCheckUpdates=prefs.getBoolean("autoCheckUpdates", true);
		topLinksEnabled=prefs.getBoolean("topLinksEnabled", false);
		topLinksWindowHours=normalizeTopLinksWindowHours(intOr(prefs, "topLinksWindowHours", 24));
		topLinksIncludeBoosts=prefs.getBoolean("topLinksIncludeBoosts", true);
		topLinksMultiSharerOnly=prefs.getBoolean("topLinksMultiSharerOnly", false);
		readLaterService=enumOr(ReadLaterService.class, prefs.getString("readLaterService", null), ReadLaterService.OFF);
		readLaterServerUrl=prefs.getString("readLaterServerUrl", "");
		readLaterApiToken=prefs.getString("readLaterApiToken", "");
		readLaterWallabagClientId=prefs.getString("readLaterWallabagClientId", "");
		readLaterWallabagClientSecret=prefs.getString("readLaterWallabagClientSecret", "");
		readLaterWallabagUsername=prefs.getString("readLaterWallabagUsername", "");
		readLaterWallabagPassword=prefs.getString("readLaterWallabagPassword", "");
		readLaterDefaultTags=prefs.getString("readLaterDefaultTags", "");
		readLaterShowCardButton=prefs.getBoolean("readLaterShowCardButton", true);
		readLaterAlsoBookmark=prefs.getBoolean("readLaterAlsoBookmark", false);
		readLaterTrustUserCerts=prefs.getBoolean("readLaterTrustUserCerts", false);
		readLaterTrustedCertHost=prefs.getString("readLaterTrustedCertHost", "");
		readLaterTrustedCertSha256=prefs.getString("readLaterTrustedCertSha256", "");


		if(!prefs.getBoolean("perAccountMigrationDone", false)){
			AccountSession account=AccountSessionManager.getInstance().getLastActiveAccount();
			if(account!=null){
				SharedPreferences accPrefs=account.getRawLocalPreferences();
				showInteractionCounts=accPrefs.getBoolean("interactionCounts", true);
				customEmojiInNames=accPrefs.getBoolean("emojiInNames", true);
				showCWs=accPrefs.getBoolean("showCWs", true);
				hideSensitiveMedia=accPrefs.getBoolean("hideSensitive", true);
				save();
			}
			// Also applies to new app installs
			prefs.edit().putBoolean("perAccountMigrationDone", true).apply();
		}
	}

	public static void save(){
		getPrefs().edit()
				.putBoolean("playGifs", playGifs)
				.putBoolean("useCustomTabs", useCustomTabs)
				.putInt("theme", theme.ordinal())
				.putBoolean("altTextReminders", altTextReminders)
				.putBoolean("confirmUnfollow", confirmUnfollow)
				.putBoolean("confirmBoost", confirmBoost)
				.putBoolean("confirmDeletePost", confirmDeletePost)
				.putBoolean("useDynamicColors", useDynamicColors)
				.putBoolean("interactionCounts", showInteractionCounts)
				.putBoolean("emojiInNames", customEmojiInNames)
				.putBoolean("showCWs", showCWs)
				.putBoolean("hideSensitive", hideSensitiveMedia)

				// MOSHIDON
				.putBoolean("loadNewPosts", loadNewPosts)
				.putBoolean("showNewPostsButton", showNewPostsButton)
				.putBoolean("trueBlackTheme", trueBlackTheme)
				.putBoolean("toolbarMarquee", toolbarMarquee)
				.putBoolean("disableSwipe", disableSwipe)
				.putBoolean("enableDeleteNotifications", enableDeleteNotifications)
				.putBoolean("translateButtonOpenedOnly", translateButtonOpenedOnly)
				.putBoolean("uniformNotificationIcon", uniformNotificationIcon)
				.putBoolean("reduceMotion", reduceMotion)
				.putBoolean("showAltIndicator", showAltIndicator)
				.putBoolean("showNoAltIndicator", showNoAltIndicator)
				// MAMMUT: G14 — inline image descriptions ("The Caption Track")
				.putBoolean("showInlineAltText", showInlineAltText)
				.putBoolean("enablePreReleases", enablePreReleases)
				.putString("prefixReplies", prefixReplies.name())
				.putBoolean("collapseLongPosts", collapseLongPosts)
				.putBoolean("spectatorMode", spectatorMode)
				.putBoolean("autoHideFab", autoHideFab)
				.putBoolean("allowRemoteLoading", allowRemoteLoading)
				.putString("autoRevealEqualSpoilers", autoRevealEqualSpoilers.name())
				.putBoolean("disableM3PillActiveIndicator", disableM3PillActiveIndicator)
				.putBoolean("displayPronounsInTimelines", displayPronounsInTimelines)
				.putBoolean("displayPronounsInThreads", displayPronounsInThreads)
				.putBoolean("displayPronounsInUserListings", displayPronounsInUserListings)
				.putBoolean("overlayMedia", overlayMedia)
				.putBoolean("showSuicideHelp", showSuicideHelp)
				.putBoolean("underlinedLinks", underlinedLinks)
				.putString("color", color.name())
				.putBoolean("likeIcon", likeIcon)
				.putBoolean("defaultToUnlistedReplies", defaultToUnlistedReplies)
				.putBoolean("doubleTapToSwipe", doubleTapToSwipe)
				.putBoolean("replyLineAboveHeader", replyLineAboveHeader)
				.putBoolean("confirmBeforeReblog", confirmBeforeReblog)
				.putBoolean("swapBookmarkWithBoostAction", swapBookmarkWithBoostAction)
				.putBoolean("hapticFeedback", hapticFeedback)
				.putBoolean("mentionRebloggerAutomatically", mentionRebloggerAutomatically)
				.putBoolean("showDividers", (postDividerStyle==null ? PostDividerStyle.NONE : postDividerStyle)!=PostDividerStyle.NONE)
				.putString("postDividerStyle", (postDividerStyle==null ? PostDividerStyle.NONE : postDividerStyle).name())
				.putString("postSpacing", (postSpacing==null ? PostSpacing.DEFAULT : postSpacing).name())
				.putBoolean("alternatingPostBackgrounds", alternatingPostBackgrounds)
				.putString("alternatingPostTintTone", (alternatingPostTintTone==null ? AlternatingPostTintTone.NEUTRAL : alternatingPostTintTone).name())
				.putInt("alternatingPostTintOpacity", PostSeparationPolicy.normalizeAlternatingTintOpacity(alternatingPostTintOpacity))
				.putBoolean("fullWidthPosts", fullWidthPosts)
				.putBoolean("relocatePublishButton", relocatePublishButton)
				.putBoolean("composeActionsAtBottom", composeActionsAtBottom)
				.putBoolean("enableDeleteNotifications", enableDeleteNotifications)
				.putBoolean("showPostsWithoutAlt", showPostsWithoutAlt)
				.putBoolean("showMediaPreview", showMediaPreview)
				.putBoolean("removeTrackingParams", removeTrackingParams)
				.putBoolean("enhanceTextSize", enhanceTextSize)
				.putString("fontFamily", fontFamily.name())
				.putBoolean("fabOnLeft", fabOnLeft)
				.putString("libreTranslateUrl", libreTranslateUrl==null ? "" : libreTranslateUrl)
				.putString("libreTranslateApiKey", libreTranslateApiKey==null ? "" : libreTranslateApiKey)
				.putString("translationService", translationService.name())
				.putString("aiAltTextApiUrl", aiAltTextApiUrl==null ? "" : aiAltTextApiUrl)
				.putString("aiAltTextApiKey", aiAltTextApiKey==null ? "" : aiAltTextApiKey)
				.putString("aiAltTextModel", aiAltTextModel==null ? "" : aiAltTextModel)
				.putString("aiAltTextPromptStyle", aiAltTextPromptStyle.name())
				.putString("aiAltTextCustomPrompt", aiAltTextCustomPrompt==null ? "" : aiAltTextCustomPrompt)
				.putBoolean("fediScrobbleEnabled", fediScrobbleEnabled)
				.putBoolean("fediScrobbleShowOnPosts", fediScrobbleShowOnPosts)
				.putBoolean("fediScrobbleOriginalPostsOnly", fediScrobbleOriginalPostsOnly)
				.putBoolean("fediScrobbleShowOnProfiles", fediScrobbleShowOnProfiles)
				.putBoolean("fediScrobbleShowArtwork", fediScrobbleShowArtwork)
				.putBoolean("fediScrobbleRequireVerified", fediScrobbleRequireVerified)
				.putBoolean("fediScrobbleFollowingOnly", fediScrobbleFollowingOnly)
				.putString("fediScrobbleUrl", fediScrobbleUrl==null ? "" : fediScrobbleUrl)
				.putBoolean("autoCheckUpdates", autoCheckUpdates)
				.putBoolean("topLinksEnabled", topLinksEnabled)
				.putInt("topLinksWindowHours", normalizeTopLinksWindowHours(topLinksWindowHours))
				.putBoolean("topLinksIncludeBoosts", topLinksIncludeBoosts)
				.putBoolean("topLinksMultiSharerOnly", topLinksMultiSharerOnly)
				.putString("readLaterService", (readLaterService==null ? ReadLaterService.OFF : readLaterService).name())
				.putString("readLaterServerUrl", readLaterServerUrl==null ? "" : readLaterServerUrl)
				.putString("readLaterApiToken", readLaterApiToken==null ? "" : readLaterApiToken)
				.putString("readLaterWallabagClientId", readLaterWallabagClientId==null ? "" : readLaterWallabagClientId)
				.putString("readLaterWallabagClientSecret", readLaterWallabagClientSecret==null ? "" : readLaterWallabagClientSecret)
				.putString("readLaterWallabagUsername", readLaterWallabagUsername==null ? "" : readLaterWallabagUsername)
				.putString("readLaterWallabagPassword", readLaterWallabagPassword==null ? "" : readLaterWallabagPassword)
				.putString("readLaterDefaultTags", readLaterDefaultTags==null ? "" : readLaterDefaultTags)
				.putBoolean("readLaterShowCardButton", readLaterShowCardButton)
				.putBoolean("readLaterAlsoBookmark", readLaterAlsoBookmark)
				.putBoolean("readLaterTrustUserCerts", readLaterTrustUserCerts)
				.putString("readLaterTrustedCertHost", readLaterTrustedCertHost==null ? "" : readLaterTrustedCertHost)
				.putString("readLaterTrustedCertSha256", readLaterTrustedCertSha256==null ? "" : readLaterTrustedCertSha256)

				.apply();
	}

	public static boolean isOptedOutOfPreReplySheet(PreReplySheetType type, Account account, String accountID){
		if(getPreReplyPrefs().getBoolean("opt_out_"+type, false))
			return true;
		if(account==null)
			return false;
		String accountKey=account.acct;
		if(!accountKey.contains("@"))
			accountKey+="@"+AccountSessionManager.get(accountID).domain;
		return getPreReplyPrefs().getBoolean("opt_out_"+type+"_"+accountKey.toLowerCase(), false);
	}

	public static void optOutOfPreReplySheet(PreReplySheetType type, Account account, String accountID){
		String key;
		if(account==null){
			key="opt_out_"+type;
		}else{
			String accountKey=account.acct;
			if(!accountKey.contains("@"))
				accountKey+="@"+AccountSessionManager.get(accountID).domain;
			key="opt_out_"+type+"_"+accountKey.toLowerCase();
		}
		getPreReplyPrefs().edit().putBoolean(key, true).apply();
	}

	public static void resetPreReplySheets(){
		getPreReplyPrefs().edit().clear().apply();
	}

	public static boolean alertSeen(String key){
		return getPreReplyPrefs().getBoolean("alertSeen_"+key, false);
	}

	public static void setAlertSeen(String key){
		getPreReplyPrefs().edit().putBoolean("alertSeen_"+key, true).apply();
	}

	public enum ThemePreference{
		AUTO,
		LIGHT,
		DARK
	}

	// MAMMUT: FONT-SPEC §3 — bundled typeface families; stored by name so
	// reordering the enum never reassigns anyone's choice
	public enum FontFamily{
		SYSTEM,
		INTER,
		SOURCE_SANS,
		LITERATA,
		ATKINSON
	}

	// MAMMUT: translation fallback selection, stored by name like the other enums
	public enum TranslationService{
		MAMMUT,
		CUSTOM,
		OFF
	}

	// MAMMUT: prompt style for OpenAI-compatible AI alt text generation
	public enum AltTextPromptStyle{
		DEFAULT,
		CONCISE,
		DETAILED,
		CUSTOM
	}

	// MAMMUT: opt-in read-later service integration
	public enum ReadLaterService{
		OFF,
		LINKDING,
		KARAKEEP,
		LINKWARDEN,
		WALLABAG,
		RAINDROP,
		READWISE,
		WEBHOOK
	}

	// MAMMUT: accessibility post separation styles
	public enum PostDividerStyle{
		NONE,
		SUBTLE,
		HIGH_CONTRAST,
		BAND
	}

	// MAMMUT: extra vertical breathing room between timeline posts
	public enum PostSpacing{
		DEFAULT,
		COMFORTABLE,
		SPACIOUS
	}

	// MAMMUT: theme-derived tint shade for alternating post backgrounds
	public enum AlternatingPostTintTone{
		NEUTRAL,
		ACCENT,
		SECONDARY,
		TERTIARY
	}

	public static PostDividerStyle resolvePostDividerStyle(String storedName, boolean legacyShowDividers){
		if(storedName!=null && !storedName.isEmpty()){
			PostDividerStyle parsed=enumValue(PostDividerStyle.class, storedName);
			if(parsed!=null)
				return parsed;
		}
		return legacyShowDividers ? PostDividerStyle.SUBTLE : PostDividerStyle.NONE;
	}

	public enum PreReplySheetType{
		OLD_POST,
		NON_MUTUAL
	}

	// MOSHIDON:
	public enum AutoRevealMode {
		NEVER,
		THREADS,
		DISCUSSIONS
	}

	// MOSHIDON:
	public enum PrefixRepliesMode {
		NEVER,
		ALWAYS,
		TO_OTHERS
	}

	// MOSHIDON: we have jason
	public static <T> T fromJson(String json, Type type, T orElse){
		if(json==null) return orElse;
		try{
			T value=gson.fromJson(json, type);
			return value==null ? orElse : value;
		}catch(JsonSyntaxException ignored){
			return orElse;
		}
	}

	// MOSHIDON: enums too!
	public static <T extends Enum<T>> T enumValue(Class<T> enumType, String name) {
		try { return Enum.valueOf(enumType, name); }
		// MAMMUT: audit R4 F2/S1.3 — valueOf throws IllegalArgumentException for an unknown
		// name; a corrupt stored value must resolve to null, not crash the load path
		catch (IllegalArgumentException | NullPointerException e) { return null; }
	}

	// MAMMUT: audit R4 F2/S1.3 — safe fallback reads for enum-valued preferences
	public static <T extends Enum<T>> T enumOr(Class<T> enumType, String name, T orElse){
		if(name==null) return orElse;
		T value=enumValue(enumType, name);
		return value==null ? orElse : value;
	}

	// MAMMUT: audit R4 F2/S1.3 — clamp a stored enum ordinal into range, defaulting to 0
	public static int ordinalOr(int stored, int enumSize){
		if(enumSize<=0) return 0;
		if(stored<0 || stored>=enumSize) return 0;
		return stored;
	}

	// MAMMUT: audit R4 F2/S1.3 — SharedPreferences.getInt/getLong throw ClassCastException
	// when the stored type disagrees (the pre-fix importer wrote longs as truncated ints);
	// these fall back to the default so one corrupt value can't loop-crash startup
	public static int intOr(SharedPreferences prefs, String key, int def){
		try{
			return prefs.getInt(key, def);
		}catch(ClassCastException e){
			return def;
		}
	}

	public static long longOr(SharedPreferences prefs, String key, long def){
		try{
			return prefs.getLong(key, def);
		}catch(ClassCastException e){
			return def;
		}
	}

	public static int normalizeTopLinksWindowHours(int hours){
		return (hours==12 || hours==24 || hours==48) ? hours : 24;
	}
}
