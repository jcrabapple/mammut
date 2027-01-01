package org.joinmastodon.android.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.net.IDN;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java normalization, validation, and sanitization rules for custom timelines.
 */
public final class TimelineInputValidator{
	private static final int MAX_DOMAIN_LENGTH=253;
	private static final int MAX_LABEL_LENGTH=63;

	private TimelineInputValidator(){}

	public enum DomainError{
		NONE,
		BLANK,
		INVALID,
		DUPLICATE
	}

	public static final class DomainValidationResult{
		@Nullable
		public final String normalizedDomain;
		@NonNull
		public final DomainError error;

		private DomainValidationResult(@Nullable String normalizedDomain, @NonNull DomainError error){
			this.normalizedDomain=normalizedDomain;
			this.error=error;
		}

		public boolean isValid(){
			return error==DomainError.NONE && normalizedDomain!=null;
		}
	}

	public static final class HashtagValidationResult{
		@Nullable
		public final String mainHashtag;
		@Nullable
		public final String customTitle;

		private HashtagValidationResult(@Nullable String mainHashtag, @Nullable String customTitle){
			this.mainHashtag=mainHashtag;
			this.customTitle=customTitle;
		}

		public boolean isValid(){
			return mainHashtag!=null && !mainHashtag.isEmpty();
		}
	}

	/**
	 * Normalizes a custom server domain input by trimming whitespace, stripping an optional
	 * http(s):// scheme and any trailing path/query/fragment, converting IDN labels to ASCII,
	 * lowercasing, and validating hostname syntax.
	 *
	 * @return normalized lowercase host, or {@code null} if blank or malformed.
	 */
	@Nullable
	public static String normalizeDomain(@Nullable String raw){
		if(raw==null) return null;
		String s=raw.trim();
		if(s.isEmpty()) return null;

		for(int i=0; i<s.length(); i++){
			if(Character.isWhitespace(s.charAt(i))) return null;
		}

		int schemeSep=s.indexOf("://");
		if(schemeSep>=0){
			String scheme=s.substring(0, schemeSep).toLowerCase(Locale.ROOT);
			if(!scheme.equals("http") && !scheme.equals("https")) return null;
			s=s.substring(schemeSep+3);
		}

		int endIdx=s.length();
		for(int i=0; i<s.length(); i++){
			char c=s.charAt(i);
			if(c=='/' || c=='?' || c=='#'){
				endIdx=i;
				break;
			}
		}
		String host=s.substring(0, endIdx);
		if(host.isEmpty()) return null;

		// Reject userinfo (@) and ports/IPv6 colons (:).
		if(host.indexOf('@')>=0 || host.indexOf(':')>=0) return null;

		// Reject leading, trailing, or consecutive dots before IDN conversion.
		if(host.startsWith(".") || host.endsWith(".") || host.contains("..")) return null;

		String asciiHost;
		try{
			asciiHost=IDN.toASCII(host).toLowerCase(Locale.ROOT);
		}catch(IllegalArgumentException e){
			return null;
		}

		if(asciiHost.isEmpty() || asciiHost.length()>MAX_DOMAIN_LENGTH) return null;
		if(asciiHost.startsWith(".") || asciiHost.endsWith(".")) return null;

		String[] labels=asciiHost.split("\\.", -1);
		if(labels.length<2) return null;

		for(String label : labels){
			if(!isValidDnsLabel(label)) return null;
		}

		String tld=labels[labels.length-1];
		if(tld.length()<2 || isAllDigits(tld)) return null;

		return asciiHost;
	}

	/**
	 * Validates a custom server domain input against existing timelines.
	 */
	@NonNull
	public static DomainValidationResult validateCustomLocalDomain(@Nullable String raw, @Nullable List<TimelineDefinition> existing){
		if(raw==null || raw.trim().isEmpty()){
			return new DomainValidationResult(null, DomainError.BLANK);
		}
		String normalized=normalizeDomain(raw);
		if(normalized==null){
			return new DomainValidationResult(null, DomainError.INVALID);
		}
		if(existing!=null){
			for(TimelineDefinition tl : existing){
				if(tl==null || tl.getType()!=TimelineDefinition.TimelineType.CUSTOM_LOCAL_TIMELINE) continue;
				String existingDomain=normalizeDomain(tl.getDomain());
				if(normalized.equals(existingDomain)){
					return new DomainValidationResult(null, DomainError.DUPLICATE);
				}
			}
		}
		return new DomainValidationResult(normalized, DomainError.NONE);
	}

	/**
	 * Normalizes a hashtag by trimming whitespace and stripping any leading '#' characters.
	 *
	 * @return normalized hashtag name, or {@code null} if empty.
	 */
	@Nullable
	public static String normalizeHashtag(@Nullable String raw){
		if(raw==null) return null;
		String s=raw.trim();
		int start=0;
		while(start<s.length() && s.charAt(start)=='#'){
			start++;
		}
		s=s.substring(start).trim();
		return s.isEmpty() ? null : s;
	}

	/**
	 * Resolves and validates hashtag timeline editor inputs for both new and existing hashtag timelines.
	 * If {@code rawMainHashtag} is empty, falls back to {@code rawTitle} as the main hashtag and clears custom title.
	 */
	@NonNull
	public static HashtagValidationResult validateHashtagInput(@Nullable String rawTitle, @Nullable String rawMainHashtag){
		String trimmedTitle=rawTitle==null ? "" : rawTitle.trim();
		String trimmedMain=rawMainHashtag==null ? "" : rawMainHashtag.trim();

		String customTitle;
		String mainHashtag;
		if(trimmedMain.isEmpty()){
			mainHashtag=normalizeHashtag(trimmedTitle);
			customTitle=null;
		}else{
			mainHashtag=normalizeHashtag(trimmedMain);
			customTitle=trimmedTitle.isEmpty() ? null : trimmedTitle;
		}

		if(mainHashtag==null){
			return new HashtagValidationResult(null, null);
		}
		return new HashtagValidationResult(mainHashtag, customTitle);
	}

	/**
	 * Returns {@code true} iff {@code tl} has a non-null type and valid required fields for its type.
	 */
	public static boolean isValidTimeline(@Nullable TimelineDefinition tl){
		if(tl==null || tl.getType()==null) return false;
		return switch(tl.getType()){
			case CUSTOM_LOCAL_TIMELINE -> normalizeDomain(tl.getDomain())!=null;
			case HASHTAG -> normalizeHashtag(tl.getHashtagName())!=null;
			case LIST -> tl.getListId()!=null && !tl.getListId().trim().isEmpty();
			default -> true;
		};
	}

	/**
	 * Filters out invalid timeline definitions, normalizes stored custom local domains,
	 * and falls back to {@link TimelineDefinition#HOME_TIMELINE} if none remain.
	 */
	@NonNull
	public static ArrayList<TimelineDefinition> sanitizeTimelines(@Nullable List<TimelineDefinition> timelines){
		ArrayList<TimelineDefinition> sanitized=new ArrayList<>();
		if(timelines!=null){
			for(TimelineDefinition tl : timelines){
				if(!isValidTimeline(tl)) continue;
				if(tl.getType()==TimelineDefinition.TimelineType.CUSTOM_LOCAL_TIMELINE){
					String normalized=normalizeDomain(tl.getDomain());
					if(normalized!=null && !normalized.equals(tl.getDomain())){
						tl.setDomain(normalized);
					}
				}
				sanitized.add(tl);
			}
		}
		if(sanitized.isEmpty()){
			sanitized.add(TimelineDefinition.HOME_TIMELINE.copy());
		}
		return sanitized;
	}

	private static boolean isValidDnsLabel(String label){
		if(label.isEmpty() || label.length()>MAX_LABEL_LENGTH) return false;
		char first=label.charAt(0);
		char last=label.charAt(label.length()-1);
		if(!isAsciiAlnum(first) || !isAsciiAlnum(last)) return false;
		for(int i=0; i<label.length(); i++){
			char c=label.charAt(i);
			if(!isAsciiAlnum(c) && c!='-') return false;
		}
		return true;
	}

	private static boolean isAsciiAlnum(char c){
		return (c>='a' && c<='z') || (c>='0' && c<='9');
	}

	private static boolean isAllDigits(String s){
		for(int i=0; i<s.length(); i++){
			char c=s.charAt(i);
			if(c<'0' || c>'9') return false;
		}
		return true;
	}
}
