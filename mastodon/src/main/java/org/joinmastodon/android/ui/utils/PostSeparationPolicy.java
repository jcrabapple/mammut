package org.joinmastodon.android.ui.utils;

import org.joinmastodon.android.GlobalUserPreferences.AlternatingPostTintTone;
import org.joinmastodon.android.GlobalUserPreferences.PostDividerStyle;
import org.joinmastodon.android.GlobalUserPreferences.PostSpacing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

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

	public static final int MIN_ALTERNATING_TINT_OPACITY_PERCENT=1;
	public static final int MAX_ALTERNATING_TINT_OPACITY_PERCENT=15;
	public static final int DEFAULT_ALTERNATING_TINT_OPACITY_PERCENT=6;

	public static int normalizeAlternatingTintOpacity(int percent){
		if(percent<=0)
			return DEFAULT_ALTERNATING_TINT_OPACITY_PERCENT;
		return Math.min(percent, MAX_ALTERNATING_TINT_OPACITY_PERCENT);
	}

	public static int alternatingTintAlpha(int opacityPercent){
		return Math.round(normalizeAlternatingTintOpacity(opacityPercent)*255f/100f);
	}

	public static int resolveAlternatingTintColor(
			AlternatingPostTintTone tone,
			int onSurfaceColor,
			int primaryColor,
			int secondaryColor,
			int tertiaryColor
	){
		AlternatingPostTintTone resolved=tone!=null ? tone : AlternatingPostTintTone.NEUTRAL;
		return switch(resolved){
			case NEUTRAL -> onSurfaceColor;
			case ACCENT -> primaryColor;
			case SECONDARY -> secondaryColor;
			case TERTIARY -> tertiaryColor;
		};
	}

	public static List<AlternatingPostTintTone> availableAlternatingTintTones(
			int onSurfaceColor,
			int primaryColor,
			int secondaryColor,
			int tertiaryColor,
			AlternatingPostTintTone currentTone
	){
		AlternatingPostTintTone resolvedCurrent=currentTone!=null ? currentTone : AlternatingPostTintTone.NEUTRAL;
		AlternatingPostTintTone[] all=AlternatingPostTintTone.values();
		ArrayList<AlternatingPostTintTone> result=new ArrayList<>(all.length);
		HashSet<Integer> seenRgb=new HashSet<>(all.length);
		for(AlternatingPostTintTone tone:all){
			int rgb=resolveAlternatingTintColor(tone, onSurfaceColor, primaryColor, secondaryColor, tertiaryColor) & 0x00FFFFFF;
			if(tone==AlternatingPostTintTone.NEUTRAL || tone==resolvedCurrent || seenRgb.add(rgb)){
				seenRgb.add(rgb);
				result.add(tone);
			}
		}
		return result;
	}

	public static int withAlpha(int color, int alpha){
		int clamped=Math.max(0, Math.min(255, alpha));
		return (clamped << 24) | (color & 0x00FFFFFF);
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

	/**
	 * Caches logical post block keys per display-item index and guards full-list
	 * resyncs behind a {@code postBlocksDirty} flag so steady-state scroll frames
	 * do not rescan {@code displayItems} or invoke {@link AlternatingPostParityTracker#syncBlockOrder}.
	 */
	public static final class PostBlockCache{
		private final ArrayList<String> blockKeysScratch=new ArrayList<>();
		private final ArrayList<String> blockKeyByItemIndex=new ArrayList<>();
		private boolean postBlocksDirty=true;

		public void markDirty(){
			postBlocksDirty=true;
		}

		public boolean isDirty(){
			return postBlocksDirty;
		}

		public boolean isEmpty(){
			return blockKeyByItemIndex.isEmpty();
		}

		public int size(){
			return blockKeyByItemIndex.size();
		}

		public String getBlockKey(int itemIndex){
			return (itemIndex>=0 && itemIndex<blockKeyByItemIndex.size())
					? blockKeyByItemIndex.get(itemIndex)
					: null;
		}

		/**
		 * Rebuilds the cached block-key index when {@code postBlocksDirty} is {@code true}
		 * and clears the dirty flag. Returns {@code true} if a sync ran, or {@code false}
		 * if the cache was already clean.
		 */
		public <T> boolean syncIfDirty(
				List<T> items,
				boolean supportsPostSeparation,
				Predicate<T> isSeparable,
				BiPredicate<T, T> shouldSeparate,
				Function<T, String> parentIdExtractor,
				AlternatingPostParityTracker parityTracker
		){
			if(!postBlocksDirty)
				return false;
			blockKeysScratch.clear();
			blockKeyByItemIndex.clear();
			postBlocksDirty=false;
			if(!supportsPostSeparation || items==null || items.isEmpty())
				return true;
			String currentBlockKey=null;
			T prevItem=null;
			for(int i=0;i<items.size();i++){
				T item=items.get(i);
				if(!isSeparable.test(item)){
					currentBlockKey=null;
					prevItem=null;
					blockKeyByItemIndex.add(null);
					continue;
				}
				if(currentBlockKey==null || prevItem==null || shouldSeparate.test(prevItem, item)){
					String parentID=parentIdExtractor.apply(item);
					currentBlockKey=parentID!=null ? parentID : ("idx_"+i);
					blockKeysScratch.add(currentBlockKey);
				}
				blockKeyByItemIndex.add(currentBlockKey);
				prevItem=item;
			}
			parityTracker.syncBlockOrder(blockKeysScratch);
			return true;
		}
	}
}
