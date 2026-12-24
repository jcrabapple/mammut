package org.joinmastodon.android.utils;

import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure-JVM helpers for indexing active timeline statuses, reconciling followed-hashtag
 * reason indicators in a single {@code O(D)} pass, planning {@code RecyclerView} adapter
 * notifications in post-edit index space, and coalescing deferred layout-time updates.
 */
public final class TimelineReasonUpdater{
	private TimelineReasonUpdater(){}

	public enum AdapterOpType{
		CHANGED,
		INSERTED,
		REMOVED
	}

	public static final class AdapterOp{
		public final AdapterOpType type;
		public final int position;

		public AdapterOp(@NonNull AdapterOpType type, int position){
			this.type=type;
			this.position=position;
		}

		public static AdapterOp changed(int position){
			return new AdapterOp(AdapterOpType.CHANGED, position);
		}

		public static AdapterOp inserted(int position){
			return new AdapterOp(AdapterOpType.INSERTED, position);
		}

		public static AdapterOp removed(int position){
			return new AdapterOp(AdapterOpType.REMOVED, position);
		}

		@Override
		public boolean equals(Object o){
			if(this==o)
				return true;
			if(!(o instanceof AdapterOp other))
				return false;
			return position==other.position && type==other.type;
		}

		@Override
		public int hashCode(){
			return Objects.hash(type, position);
		}

		@Override
		public String toString(){
			return type+"("+position+")";
		}
	}

	/**
	 * Abstraction over display-item rows so reconciliation can run identically against
	 * {@code StatusDisplayItem} in production and lightweight items in pure-JVM tests.
	 */
	public interface DisplayItemBridge<T>{
		@Nullable
		String getParentID(@NonNull T item);

		boolean isFollowedHashtagLine(@NonNull T item);

		@Nullable
		String getFollowedHashtagKey(@NonNull T item);

		@Nullable
		T getExtra(@NonNull T followedHashtagLine);

		boolean canWrapAsExtra(@NonNull T item);

		@Nullable
		T buildFollowedHashtagLine(@NonNull String parentID, @NonNull List<String> matchedTags, @Nullable T extra);
	}

	/**
	 * Builds a status lookup table from {@code data} and {@code preloadedData} matching
	 * {@code StatusListFragment.getStatusByID} precedence ({@code data} wins over
	 * {@code preloadedData}, and earlier entries win over later duplicates).
	 */
	@NonNull
	public static Map<String, Status> indexStatuses(@Nullable List<Status> data, @Nullable List<Status> preloadedData){
		int capacity=(data!=null ? data.size() : 0)+(preloadedData!=null ? preloadedData.size() : 0);
		if(capacity==0)
			return Collections.emptyMap();
		HashMap<String, Status> index=new HashMap<>(Math.max(16, (int)(capacity/0.75f)+1));
		if(data!=null){
			for(Status s:data){
				if(s!=null && s.id!=null)
					index.putIfAbsent(s.id, s);
			}
		}
		if(preloadedData!=null){
			for(Status s:preloadedData){
				if(s!=null && s.id!=null)
					index.putIfAbsent(s.id, s);
			}
		}
		return index;
	}

	/**
	 * Reconciles followed-hashtag reason rows across {@code displayItems} in a single
	 * {@code O(D)} pass.
	 *
	 * <p>In-place replacements are applied directly to {@code displayItems}. On the first
	 * structural insert or remove, a replacement {@link ArrayList} is lazily allocated so
	 * all structural shifts occur in a single {@code O(D)} copy and committed back via
	 * {@link List#clear()} and {@link List#addAll(java.util.Collection)}.
	 *
	 * @param updatedAccountIDs if non-null, only statuses authored by an account ID in this
	 *                          set are evaluated; if empty, returns immediately; if null,
	 *                          evaluates all displayed statuses.
	 * @return ordered adapter notifications in post-edit index space.
	 */
	@NonNull
	public static <T> List<AdapterOp> reconcileDisplayItems(
			@NonNull List<T> displayItems,
			@NonNull Map<String, Status> statusByID,
			@Nullable String selfAccountID,
			@NonNull Map<String, Relationship> relationships,
			@Nullable Set<String> followedHashtagsLower,
			@Nullable Set<String> updatedAccountIDs,
			@NonNull DisplayItemBridge<T> bridge){
		if(displayItems.isEmpty())
			return Collections.emptyList();
		if(updatedAccountIDs!=null && updatedAccountIDs.isEmpty())
			return Collections.emptyList();

		List<AdapterOp> ops=null;
		ArrayList<T> rebuilt=null;
		int copiedUpTo=0;
		int delta=0;
		int size=displayItems.size();
		int i=0;
		while(i<size){
			int start=i;
			String parentID=bridge.getParentID(displayItems.get(start));
			i++;
			while(i<size && Objects.equals(bridge.getParentID(displayItems.get(i)), parentID)){
				i++;
			}

			Status s=parentID!=null ? statusByID.get(parentID) : null;
			boolean skip=s==null;
			if(!skip && updatedAccountIDs!=null){
				skip=s.account==null || !updatedAccountIDs.contains(s.account.id);
			}

			AdapterOpType action=null;
			T newItem=null;
			if(!skip){
				Relationship rel=s.account!=null ? relationships.get(s.account.id) : null;
				List<String> matchedTags=TimelineReasonResolver.findFollowedHashtagsForHomePost(
						s,
						selfAccountID,
						rel,
						followedHashtagsLower);
				String desiredKey=matchedTags.isEmpty() ? null : TimelineReasonResolver.formatFollowedHashtagsSummary(matchedTags);
				T first=displayItems.get(start);
				if(bridge.isFollowedHashtagLine(first)){
					if(!Objects.equals(bridge.getFollowedHashtagKey(first), desiredKey)){
						T existingExtra=bridge.getExtra(first);
						if(desiredKey==null){
							if(existingExtra!=null){
								action=AdapterOpType.CHANGED;
								newItem=existingExtra;
							}else{
								action=AdapterOpType.REMOVED;
							}
						}else{
							T replacement=bridge.buildFollowedHashtagLine(s.id, matchedTags, existingExtra);
							if(replacement!=null){
								action=AdapterOpType.CHANGED;
								newItem=replacement;
							}
						}
					}
				}else if(desiredKey!=null){
					if(bridge.canWrapAsExtra(first)){
						T hashtagLine=bridge.buildFollowedHashtagLine(s.id, matchedTags, first);
						if(hashtagLine!=null){
							action=AdapterOpType.CHANGED;
							newItem=hashtagLine;
						}
					}else{
						T hashtagLine=bridge.buildFollowedHashtagLine(s.id, matchedTags, null);
						if(hashtagLine!=null){
							action=AdapterOpType.INSERTED;
							newItem=hashtagLine;
						}
					}
				}
			}

			if(action==null)
				continue;

			if(ops==null)
				ops=new ArrayList<>();
			int editPos=start+delta;
			switch(action){
				case CHANGED -> {
					if(rebuilt==null){
						displayItems.set(start, newItem);
					}else{
						if(copiedUpTo<start)
							rebuilt.addAll(displayItems.subList(copiedUpTo, start));
						rebuilt.add(newItem);
						copiedUpTo=start+1;
					}
					ops.add(AdapterOp.changed(editPos));
				}
				case REMOVED -> {
					if(rebuilt==null){
						rebuilt=new ArrayList<>(size);
					}
					if(copiedUpTo<start)
						rebuilt.addAll(displayItems.subList(copiedUpTo, start));
					copiedUpTo=start+1;
					ops.add(AdapterOp.removed(editPos));
					delta--;
				}
				case INSERTED -> {
					if(rebuilt==null){
						rebuilt=new ArrayList<>(size+1);
					}
					if(copiedUpTo<start)
						rebuilt.addAll(displayItems.subList(copiedUpTo, start));
					rebuilt.add(newItem);
					copiedUpTo=start;
					ops.add(AdapterOp.inserted(editPos));
					delta++;
				}
			}
		}

		if(rebuilt!=null){
			if(copiedUpTo<size)
				rebuilt.addAll(displayItems.subList(copiedUpTo, size));
			displayItems.clear();
			displayItems.addAll(rebuilt);
		}
		return ops==null ? Collections.emptyList() : ops;
	}

	/**
	 * Coalesces deferred reason-indicator updates arriving while {@code RecyclerView}
	 * is computing layout. Scoped account-ID batches are unioned; any full pass ({@code null})
	 * promotes the pending batch to a full pass.
	 */
	public static final class PendingUpdateBatch{
		private boolean scheduled;
		private boolean fullPassPending;
		@Nullable
		private HashSet<String> pendingAccountIDs;

		/**
		 * Records a deferred update.
		 *
		 * @return {@code true} if the caller should schedule a flush runnable (no flush is
		 *         currently scheduled), {@code false} if coalesced into an already-scheduled
		 *         flush or if {@code updatedAccountIDs} is empty.
		 */
		public boolean recordDeferred(@Nullable Set<String> updatedAccountIDs){
			if(updatedAccountIDs==null){
				fullPassPending=true;
				pendingAccountIDs=null;
			}else if(!updatedAccountIDs.isEmpty()){
				if(!fullPassPending){
					if(pendingAccountIDs==null)
						pendingAccountIDs=new HashSet<>();
					pendingAccountIDs.addAll(updatedAccountIDs);
				}
			}else{
				return false;
			}
			if(!scheduled){
				scheduled=true;
				return true;
			}
			return false;
		}

		public boolean hasPending(){
			return fullPassPending || (pendingAccountIDs!=null && !pendingAccountIDs.isEmpty());
		}

		/**
		 * Consumes and resets the pending batch.
		 *
		 * @return {@code null} for a full pass, or the union of pending account IDs.
		 */
		@Nullable
		public Set<String> consumePending(){
			scheduled=false;
			if(fullPassPending){
				fullPassPending=false;
				pendingAccountIDs=null;
				return null;
			}
			Set<String> ids=pendingAccountIDs;
			pendingAccountIDs=null;
			return ids==null ? Collections.emptySet() : ids;
		}

		public void clear(){
			scheduled=false;
			fullPassPending=false;
			pendingAccountIDs=null;
		}
	}
}
