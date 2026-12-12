package org.joinmastodon.android.utils;

import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import androidx.annotation.Nullable;

/**
 * Pure JVM logic for determining why a post appears in the user's Home timeline
 * when the post is not from an account the user follows (e.g., via a followed hashtag).
 */
public final class TimelineReasonResolver{
	public static final int MAX_DISPLAYED_HASHTAGS=2;

	private TimelineReasonResolver(){}

	/**
	 * Normalizes a hashtag name for case-insensitive matching (trims whitespace,
	 * strips leading '#', lowercases in {@link Locale#ROOT}).
	 */
	@Nullable
	public static String normalizeTagName(@Nullable String raw){
		if(raw==null)
			return null;
		String s=raw.trim();
		while(s.startsWith("#"))
			s=s.substring(1).trim();
		if(s.isEmpty())
			return null;
		return s.toLowerCase(Locale.ROOT);
	}

	/**
	 * Returns the list of hashtag names (preserving the post's casing, without leading '#')
	 * that caused {@code status} to appear in the user's Home timeline via a followed hashtag.
	 *
	 * <p>Returns an empty list for:
	 * <ul>
	 *   <li>boosts (already explained by the boost header line)</li>
	 *   <li>the user's own posts</li>
	 *   <li>posts from accounts whose relationship has not yet been loaded</li>
	 *   <li>posts from accounts the user directly follows</li>
	 *   <li>posts with no matching followed hashtags</li>
	 * </ul>
	 */
	public static List<String> findFollowedHashtagsForHomePost(
			@Nullable Status status,
			@Nullable String selfAccountID,
			@Nullable Relationship authorRelationship,
			@Nullable Set<String> followedHashtagsLower){
		if(status==null || status.reblog!=null || status.account==null)
			return Collections.emptyList();
		if(selfAccountID!=null && selfAccountID.equals(status.account.id))
			return Collections.emptyList();
		if(authorRelationship==null || authorRelationship.following)
			return Collections.emptyList();
		if(followedHashtagsLower==null || followedHashtagsLower.isEmpty())
			return Collections.emptyList();
		if(status.tags==null || status.tags.isEmpty())
			return Collections.emptyList();

		List<String> matched=null;
		Set<String> seen=null;
		for(Hashtag tag:status.tags){
			if(tag==null)
				continue;
			String normalized=normalizeTagName(tag.name);
			if(normalized==null || !followedHashtagsLower.contains(normalized))
				continue;
			if(seen==null)
				seen=new HashSet<>();
			if(!seen.add(normalized))
				continue;
			if(matched==null)
				matched=new ArrayList<>();
			String display=tag.name.trim();
			while(display.startsWith("#"))
				display=display.substring(1).trim();
			matched.add(display.isEmpty() ? normalized : display);
		}
		return matched==null ? Collections.emptyList() : matched;
	}

	/**
	 * Formats matched hashtag names into a compact display summary:
	 * <ul>
	 *   <li>1 tag: {@code #Photography}</li>
	 *   <li>2 tags: {@code #Photography, #Linux}</li>
	 *   <li>3+ tags: {@code #Photography, #Linux +1}</li>
	 * </ul>
	 */
	public static String formatFollowedHashtagsSummary(@Nullable List<String> matchedTags){
		if(matchedTags==null || matchedTags.isEmpty())
			return "";
		StringBuilder sb=new StringBuilder();
		int limit=Math.min(matchedTags.size(), MAX_DISPLAYED_HASHTAGS);
		for(int i=0;i<limit;i++){
			if(i>0)
				sb.append(", ");
			sb.append('#').append(matchedTags.get(i));
		}
		int extra=matchedTags.size()-limit;
		if(extra>0)
			sb.append(" +").append(extra);
		return sb.toString();
	}
}
