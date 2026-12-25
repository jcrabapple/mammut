package org.joinmastodon.android.api.session;

import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.utils.ObjectIdComparator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure helper for anchored home-timeline marker window pagination, chronological merging,
 * gap boundary reconciliation, and restore guard policies.
 */
public final class HomeMarkerWindowHelper{
	public static final int ANCHORED_HALF_WINDOW_LIMIT=20;
	public static final int FALLBACK_FULL_WINDOW_LIMIT=40;

	private HomeMarkerWindowHelper(){}

	public static final class PageParams{
		public final String maxID;
		public final String minID;
		public final int limit;
		public final String sinceID;

		public PageParams(String maxID, String minID, int limit, String sinceID){
			this.maxID=maxID;
			this.minID=minID;
			this.limit=limit;
			this.sinceID=sinceID;
		}
	}

	public static final class MergeResult{
		public final List<Status> merged;
		public final List<Status> added;
		public final List<Status> changedForCache;

		public MergeResult(List<Status> merged, List<Status> added, List<Status> changedForCache){
			this.merged=merged;
			this.added=added;
			this.changedForCache=changedForCache;
		}
	}

	/**
	 * Single-attempt retry guard: allows at most one anchored fetch attempt for a given marker ID.
	 */
	public static boolean shouldAttemptFetch(String pendingMarkerId, String lastFetchedMarkerId){
		if(pendingMarkerId==null || pendingMarkerId.isEmpty())
			return false;
		return !pendingMarkerId.equals(lastFetchedMarkerId);
	}

	/**
	 * Returns true when marker restoration lands below the top item and the user preference
	 * allows displaying the new-posts pill.
	 */
	public static boolean shouldShowNewPostsButton(int targetDisplayIndex, boolean showNewPostsButtonPref){
		return targetDisplayIndex>0 && showNewPostsButtonPref;
	}

	/**
	 * Phase 1 request parameters: fetch posts immediately newer than {@code markerId} using {@code min_id}.
	 */
	public static PageParams buildNewerPageParams(String markerId){
		return buildNewerPageParams(markerId, ANCHORED_HALF_WINDOW_LIMIT);
	}

	public static PageParams buildNewerPageParams(String markerId, int halfLimit){
		return new PageParams(null, markerId, halfLimit, null);
	}

	/**
	 * Phase 2 request parameters: anchor {@code max_id} to the oldest status returned by Phase 1 so
	 * the response starts at {@code markerId} (or the nearest older surviving post if deleted) and
	 * works for both numeric Snowflake IDs and non-numeric Fediverse IDs. If Phase 1 was empty (no
	 * posts newer than {@code markerId}), falls back to fetching the latest full window.
	 */
	public static PageParams buildOlderPageParams(List<Status> newerPage){
		return buildOlderPageParams(newerPage, ANCHORED_HALF_WINDOW_LIMIT, FALLBACK_FULL_WINDOW_LIMIT);
	}

	public static PageParams buildOlderPageParams(List<Status> newerPage, int halfLimit, int fullLimit){
		String oldestNewerId=findOldestId(newerPage);
		if(oldestNewerId!=null){
			return new PageParams(oldestNewerId, null, halfLimit, null);
		}
		return new PageParams(null, null, fullLimit, null);
	}

	/**
	 * Combines Phase 1 (newer) and Phase 2 (older/inclusive) pages into a single deduplicated,
	 * newest-first raw timeline window.
	 */
	public static List<Status> combineRawWindow(List<Status> newerPage, List<Status> olderPage){
		List<Status> combined=new ArrayList<>();
		Set<String> seen=new HashSet<>();
		appendUniqueValid(combined, seen, newerPage);
		appendUniqueValid(combined, seen, olderPage);
		combined.sort((a, b)->ObjectIdComparator.INSTANCE.compare(b.id, a.id));
		return combined;
	}

	/**
	 * Merges a filtered marker window into the existing timeline in descending chronological order,
	 * recomputing {@code hasGapAfter} flags using the unfiltered raw window bounds so exact
	 * intersections clear gaps and non-intersecting boundaries preserve or insert gaps accurately.
	 */
	public static MergeResult mergeWindow(List<Status> existing, List<Status> rawWindow, List<Status> filteredWindow){
		List<Status> safeExisting=existing==null ? Collections.emptyList() : existing;
		if(rawWindow==null || rawWindow.isEmpty()){
			return new MergeResult(new ArrayList<>(safeExisting), Collections.emptyList(), Collections.emptyList());
		}

		String rawNewestId=findNewestId(rawWindow);
		String rawOldestId=findOldestId(rawWindow);
		if(rawNewestId==null || rawOldestId==null){
			return new MergeResult(new ArrayList<>(safeExisting), Collections.emptyList(), Collections.emptyList());
		}

		// Snapshot original existing order and gap flags before mutating anything.
		List<String> origIds=new ArrayList<>(safeExisting.size());
		List<Boolean> origGaps=new ArrayList<>(safeExisting.size());
		Map<String, Boolean> origGapById=new HashMap<>(safeExisting.size());
		Set<String> existingIds=new HashSet<>(safeExisting.size());
		List<Status> merged=new ArrayList<>(safeExisting.size()+(filteredWindow==null ? 0 : filteredWindow.size()));

		for(Status s:safeExisting){
			if(s==null || s.id==null || s.id.isEmpty())
				continue;
			if(existingIds.add(s.id)){
				origIds.add(s.id);
				origGaps.add(s.hasGapAfter);
				origGapById.put(s.id, s.hasGapAfter);
				merged.add(s);
			}
		}

		List<Status> added=new ArrayList<>();
		Set<String> addedIds=new HashSet<>();
		if(filteredWindow!=null){
			for(Status s:filteredWindow){
				if(s==null || s.id==null || s.id.isEmpty())
					continue;
				if(!existingIds.contains(s.id) && addedIds.add(s.id)){
					added.add(s);
					merged.add(s);
				}
			}
		}

		// Sort merged list newest-first (descending ID order).
		merged.sort((a, b)->ObjectIdComparator.INSTANCE.compare(b.id, a.id));

		// Recompute hasGapAfter for every adjacent pair (A, B) in merged:
		// No gap exists iff [B.id, A.id] is covered either by the contiguous raw window
		// [rawOldestId, rawNewestId] or by an already-contiguous adjacent pair in the original list.
		for(int i=0; i<merged.size(); i++){
			Status current=merged.get(i);
			if(i==merged.size()-1){
				current.hasGapAfter=false;
				continue;
			}
			Status next=merged.get(i+1);
			boolean coveredByWindow=ObjectIdComparator.INSTANCE.compare(rawNewestId, current.id)>=0
					&& ObjectIdComparator.INSTANCE.compare(rawOldestId, next.id)<=0;
			boolean coveredByExisting=isCoveredByExistingContiguousSpan(origIds, origGaps, current.id, next.id);
			current.hasGapAfter=!(coveredByWindow || coveredByExisting);
		}

		// Collect all statuses that need to be persisted to SQLite cache:
		// all newly added statuses plus any existing statuses whose hasGapAfter flag changed.
		List<Status> changedForCache=new ArrayList<>(added);
		for(Status s:merged){
			if(existingIds.contains(s.id)){
				Boolean oldGap=origGapById.get(s.id);
				if(oldGap!=null && oldGap!=s.hasGapAfter){
					changedForCache.add(s);
				}
			}
		}

		return new MergeResult(merged, added, changedForCache);
	}

	private static boolean isCoveredByExistingContiguousSpan(List<String> origIds, List<Boolean> origGaps, String upperId, String lowerId){
		for(int k=0; k<origIds.size()-1; k++){
			if(Boolean.TRUE.equals(origGaps.get(k)))
				continue;
			if(ObjectIdComparator.INSTANCE.compare(origIds.get(k), upperId)>=0
					&& ObjectIdComparator.INSTANCE.compare(origIds.get(k+1), lowerId)<=0){
				return true;
			}
		}
		return false;
	}

	private static void appendUniqueValid(List<Status> target, Set<String> seen, List<Status> source){
		if(source==null)
			return;
		for(Status s:source){
			if(s==null || s.id==null || s.id.isEmpty())
				continue;
			if(seen.add(s.id)){
				target.add(s);
			}
		}
	}

	private static String findNewestId(List<Status> statuses){
		if(statuses==null)
			return null;
		String newest=null;
		for(Status s:statuses){
			if(s==null || s.id==null || s.id.isEmpty())
				continue;
			if(newest==null || ObjectIdComparator.INSTANCE.compare(s.id, newest)>0){
				newest=s.id;
			}
		}
		return newest;
	}

	private static String findOldestId(List<Status> statuses){
		if(statuses==null)
			return null;
		String oldest=null;
		for(Status s:statuses){
			if(s==null || s.id==null || s.id.isEmpty())
				continue;
			if(oldest==null || ObjectIdComparator.INSTANCE.compare(s.id, oldest)<0){
				oldest=s.id;
			}
		}
		return oldest;
	}
}
