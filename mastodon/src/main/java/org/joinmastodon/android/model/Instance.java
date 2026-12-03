package org.joinmastodon.android.model;

import com.google.gson.annotations.SerializedName;

import org.joinmastodon.android.api.ObjectValidationException;
import org.joinmastodon.android.api.RequiredField;
import org.joinmastodon.android.model.catalog.CatalogInstance;
import org.parceler.Parcel;

import java.net.IDN;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import androidx.annotation.Nullable;

public abstract class Instance extends BaseModel{
	/**
	 * The title of the website.
	 */
	@RequiredField
	public String title;
	/**
	 * Admin-defined description of the Mastodon site.
	 */
	@RequiredField
	public String description;
	/**
	 * The version of Mastodon installed on the instance.
	 */
	@RequiredField
	public String version;
	/**
	 * Primary languages of the website and its staff.
	 */
//	@RequiredField
	public List<String> languages;


	public List<Rule> rules;
	public Configuration configuration;

	// non-standard field in some Mastodon forks
	public int maxTootChars;

	// MOSHIDON: this is for translation support detection.
	public V2 v2;

	// MOSHIDON: we got pleroma babyyyyyy
	public Pleroma pleroma;
	public PleromaPollLimits pollLimits;

	// MOSHIDON:
	/** like uri, but always without scheme and trailing slash */
	public transient String normalizedUri;

	@Override
	public void postprocess() throws ObjectValidationException{
		super.postprocess();
		if(rules==null)
			rules=Collections.emptyList();
	}

	public CatalogInstance toCatalogInstance(){
		CatalogInstance ci=new CatalogInstance();
		ci.domain=getDomain();
		ci.normalizedDomain=IDN.toUnicode(getDomain());
		ci.description=description.trim();
		if(languages!=null && !languages.isEmpty()){
			ci.language=languages.get(0);
			ci.languages=languages;
		}else{
			ci.languages=List.of();
			ci.language="unknown";
		}
		ci.proxiedThumbnail=getThumbnailURL();
//		if(stats!=null)
//			ci.totalUsers=stats.userCount;
		return ci;
	}

	public abstract String getDomain();
	public abstract Account getContactAccount();
	public abstract String getContactEmail();
	public abstract boolean areRegistrationsOpen();
	public abstract boolean isSignupReasonRequired();
	public abstract boolean areInvitesEnabled();
	public abstract String getThumbnailURL();
	public abstract int getVersion();
	public abstract long getApiVersion(String name);

	public long getApiVersion(){
		return getApiVersion("mastodon");
	}

	public boolean supportsQuotePostAuthoring(){
		return getApiVersion()>=7;
	}

	/**
	 * MAMMUT: Mastodon 5.0 advertises {@code registrations.oauth: true} on {@code /api/v2/instance}
	 * when sign-up should use {@code GET /oauth/authorize?prompt=create} instead of the deprecated
	 * {@code POST /api/v1/accounts} endpoint.
	 */
	public boolean supportsOAuthSignup(){
		return false;
	}

	/** MAMMUT: Mastodon 5.0 (API v12+) server-side Home timeline filter query parameters. */
	public boolean supportsHomeTimelineFiltering(){
		return getApiVersion()>=12;
	}

	/** MAMMUT: Mastodon 5.0 (API v12+) {@code posting:default:spoiler_field} preference. */
	public boolean supportsDefaultSpoilerField(){
		return getApiVersion()>=12;
	}

	/**
	 * MAMMUT: Mastodon 4.3+ exposes the server's WebPush VAPID public key under
	 * {@code configuration.vapid.public_key} on {@code /api/v2/instance}, and Mastodon 5.0
	 * removed the deprecated {@code Application.vapid_key} field.
	 */
	@Nullable
	public String getVapidPublicKey(){
		if(configuration!=null && configuration.vapid!=null && configuration.vapid.publicKey!=null){
			String key=configuration.vapid.publicKey.trim();
			if(!key.isEmpty())
				return key;
		}
		return null;
	}

	// MOSHIDON:
	public boolean isAkkoma() {
		return pleroma != null;
	}

	public boolean isPixelfed() {
		return version.contains("compatible; Pixelfed");
	}

	// For both Iceshrimp-JS and Iceshrimp.NET
	public boolean isIceshrimp() {
		return version.contains("compatible; Iceshrimp");
	}

	// MOSHIDON: Only for Iceshrimp-JS
	public boolean isIceshrimpJs() {
		return version.contains("compatible; Iceshrimp "); // Iceshrimp.NET will not have a space immediately after
	}

	public enum Feature {
		BUBBLE_TIMELINE,
		MACHINE_TRANSLATION
	}

	public boolean hasFeature(Feature feature) {
		Optional<List<String>> pleromaFeatures = Optional.ofNullable(pleroma)
				.map(p -> p.metadata)
				.map(m -> m.features);

		return switch (feature) {
			case BUBBLE_TIMELINE -> pleromaFeatures
					.map(f -> f.contains("bubble_timeline"))
					.orElse(false);
			case MACHINE_TRANSLATION -> pleromaFeatures
					.map(f -> f.contains("akkoma:machine_translation"))
					.orElse(false);
		};
	}

	@Parcel
	public static class Rule{
		public String id;
		public String text;
		public String hint;
		public Map<String, Translation> translations;

		public transient CharSequence parsedText;
		public transient CharSequence parsedHint;
		public transient boolean hintExpanded;

		private Translation findTranslationForCurrentLocale(){
			if(translations==null || translations.isEmpty())
				return null;
			Locale locale=Locale.getDefault();
			Translation t=translations.get(locale.toLanguageTag());
			if(t!=null)
				return t;
			return translations.get(locale.getLanguage());
		}

		public String getTranslatedText(){
			Translation translation=findTranslationForCurrentLocale();
			return translation==null || translation.text==null ? text : translation.text;
		}

		public String getTranslatedHint(){
			Translation translation=findTranslationForCurrentLocale();
			return translation==null || translation.hint==null ? hint : translation.hint;
		}

		@Parcel
		public static class Translation{
			public String text;
			public String hint;
		}
	}

	@Parcel
	public static class Configuration{
		public StatusesConfiguration statuses;
		public MediaAttachmentsConfiguration mediaAttachments;
		public PollsConfiguration polls;
		public URLsConfiguration urls;
		public TimelineAccessConfiguration timelineAccess;
		public VapidConfiguration vapid;

		// MOSHIDON: the reactions stuff
		public ReactionsConfiguration reactions;
	}

	@Parcel
	public static class VapidConfiguration{
		public String publicKey;
	}

	@Parcel
	public static class StatusesConfiguration{
		public int maxCharacters;
		public int maxMediaAttachments;
		public int charactersReservedPerUrl;
	}

	@Parcel
	public static class MediaAttachmentsConfiguration{
		public List<String> supportedMimeTypes;
		public int imageSizeLimit;
		public int imageMatrixLimit;
		public int videoSizeLimit;
		public int videoFrameRateLimit;
		public int videoMatrixLimit;
	}

	@Parcel
	public static class PollsConfiguration{
		public int maxOptions;
		public int maxCharactersPerOption;
		public int minExpiration;
		public int maxExpiration;
	}

	@Parcel
	public static class URLsConfiguration{
		public String streaming;
		public String status;
		public String about;
		public String privacyPolicy;
		public String termsOfService;
	}

	@Parcel
	public static class TimelineAccessConfiguration{
		public TimelineAccessConfigurationItem liveFeeds;
		public TimelineAccessConfigurationItem hashtagFeeds;
		public TimelineAccessConfigurationItem trendingLinkFeeds;
	}

	@Parcel
	public static class TimelineAccessConfigurationItem{
		public TimelineAccessValue local;
		public TimelineAccessValue remote;
	}

	public enum TimelineAccessValue{
		@SerializedName("public")
		PUBLIC,
		@SerializedName("authenticated")
		AUTHENTICATED,
		@SerializedName("disabled")
		DISABLED
	}

	// MOSHIDON: the reactions stuff
	@Parcel
	public static class ReactionsConfiguration {
		public int maxReactions;
		public String defaultReaction;
	}

	// MOSHIDON: we check for translation support, so this needs to be here
	@Parcel
	public static class V2 extends BaseModel {
		public V2.Configuration configuration;

		@Parcel
		public static class Configuration {
			public TranslationConfiguration translation;
		}

		@Parcel
		public static class TranslationConfiguration{
			public boolean enabled;
		}
	}

	// MOSHIDON: more pleroma :D
	@Parcel
	public static class Pleroma extends BaseModel {
		public Pleroma.Metadata metadata;

		@Parcel
		public static class Metadata {
			public List<String> features;
			public Pleroma.Metadata.FieldsLimits fieldsLimits;

			@Parcel
			public static class FieldsLimits {
				public long maxFields;
				public long maxRemoteFields;
				public long nameLength;
				public long valueLength;
			}
		}
	}

	@Parcel
	public static class PleromaPollLimits {
		public long maxExpiration;
		public long maxOptionChars;
		public long maxOptions;
		public long minExpiration;
	}
}
