package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * Pure policy helpers for accessibility timeline post separation (dividers, spacing,
 * and alternating post backgrounds). Intentionally free of Android runtime dependencies
 * so it can be unit-tested directly on the JVM.
 */
public final class PostSeparationPolicy{
	private PostSeparationPolicy(){
	}

	public static int extraSpacingDp(PostSpacing spacing){
		if(spacing==null)
			return 0;
		return switch(spacing){
			case DEFAULT -> 0;
			case COMFORTABLE -> 8;
			case SPACIOUS -> 16;
		};
	}

	public static int bandHeightDp(PostDividerStyle style){
		return style==PostDividerStyle.BAND ? 6 : 0;
	}

	public static float dividerStrokeDp(PostDividerStyle style, float themeDefaultDp){
		if(style==null)
			return 0f;
		return switch(style){
			case NONE -> 0f;
			case SUBTLE -> themeDefaultDp;
			case HIGH_CONTRAST -> 2f;
			case BAND -> 6f;
		};
	}

	public static int boundaryBottomOffsetDp(PostDividerStyle style, PostSpacing spacing){
		return extraSpacingDp(spacing)+bandHeightDp(style);
	}

	public static int alternatingTintAlpha(boolean isDarkOrTrueBlack){
		return isDarkOrTrueBlack ? 16 : 13;
	}

	/**
	 * Tracks alternating tint parity per logical post block key so existing posts keep
	 * their assigned background when new posts are prepended at the top or appended at
	 * the bottom (avoiding visual flicker on scroll/refresh).
	 */
	public static final class AlternatingPostParityTracker{
		private final HashMap<String, Boolean> tintedByBlockKey=new HashMap<>();

		public void syncBlockOrder(List<String> blockKeys){
			if(blockKeys==null || blockKeys.isEmpty())
				return;

			boolean allKnown=true;
			for(int i=0;i<blockKeys.size();i++){
				String key=blockKeys.get(i);
				if(key!=null && !tintedByBlockKey.containsKey(key)){
					allKnown=false;
					break;
				}
			}
			if(allKnown)
				return;

			ArrayList<String> ordered=new ArrayList<>(blockKeys.size());
			HashSet<String> seen=new HashSet<>(blockKeys.size());
			for(int i=0;i<blockKeys.size();i++){
				String key=blockKeys.get(i);
				if(key!=null && seen.add(key))
					ordered.add(key);
			}
			if(ordered.isEmpty())
				return;

			int firstKnownIdx=-1;
			for(int i=0;i<ordered.size();i++){
				if(tintedByBlockKey.containsKey(ordered.get(i))){
					firstKnownIdx=i;
					break;
				}
			}

			if(firstKnownIdx==-1){
				for(int i=0;i<ordered.size();i++){
					tintedByBlockKey.put(ordered.get(i), (i & 1)==1);
				}
				return;
			}

			// Walk backwards from the first known key so newly prepended runs alternate cleanly
			// without flipping any existing post below them.
			boolean polarity=Boolean.TRUE.equals(tintedByBlockKey.get(ordered.get(firstKnownIdx)));
			for(int i=firstKnownIdx-1;i>=0;i--){
				polarity=!polarity;
				tintedByBlockKey.put(ordered.get(i), polarity);
			}

			// Walk forwards from the first known key, keeping all existing assignments and
			// alternating newly appended (or gap-inserted) runs from the preceding known key.
			boolean lastPolarity=Boolean.TRUE.equals(tintedByBlockKey.get(ordered.get(firstKnownIdx)));
			for(int i=firstKnownIdx+1;i<ordered.size();i++){
				String key=ordered.get(i);
				Boolean existing=tintedByBlockKey.get(key);
				if(existing!=null){
					lastPolarity=existing;
				}else{
					lastPolarity=!lastPolarity;
					tintedByBlockKey.put(key, lastPolarity);
				}
			}
		}

		public boolean isTinted(String blockKey){
			return blockKey!=null && Boolean.TRUE.equals(tintedByBlockKey.get(blockKey));
		}

		public void clear(){
			tintedByBlockKey.clear();
		}
	}
}
