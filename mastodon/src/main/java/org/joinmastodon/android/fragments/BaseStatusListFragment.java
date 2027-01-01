package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.app.assist.AssistContent;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.TranslateAnimation;
import android.widget.ImageButton;
import android.widget.Toolbar;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.accounts.GetAccountRelationships;
import org.joinmastodon.android.api.requests.polls.SubmitPollVote;
import org.joinmastodon.android.api.requests.statuses.GetStatusByID;
import org.joinmastodon.android.api.requests.statuses.GetStatusesByIDs;
import org.joinmastodon.android.api.requests.statuses.TranslateStatus;
import org.joinmastodon.android.api.LibreTranslateClient;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.PollUpdatedEvent;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.DisplayItemsParent;
import org.joinmastodon.android.model.Poll;
import org.joinmastodon.android.model.Relationship;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.Translation;
import org.joinmastodon.android.ui.BetterItemAnimator;
import org.joinmastodon.android.ui.SwitchableSelectorDrawable;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.PhotoLayoutHelper;
import org.joinmastodon.android.ui.displayitems.AccountStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.GapStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.HashtagStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.MediaGridStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.NestedQuoteStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.PollFooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.PollOptionStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.SpoilerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TextStatusDisplayItem;
import org.joinmastodon.android.ui.drawables.QuoteCardDrawable;
import org.joinmastodon.android.ui.photoviewer.PhotoViewer;
import org.joinmastodon.android.ui.photoviewer.PhotoViewerHost;
import org.joinmastodon.android.ui.sheets.NonMutualPreReplySheet;
import org.joinmastodon.android.ui.sheets.OldPostPreReplySheet;
import org.joinmastodon.android.ui.utils.MediaAttachmentViewController;
import org.joinmastodon.android.ui.utils.PostSeparationPolicy;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.MediaGridLayout;
import org.joinmastodon.android.utils.ProvidesAssistContent;
import org.joinmastodon.android.utils.TypedObjectPool;
import org.parceler.Parcels;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.imageloader.ImageLoaderRecyclerAdapter;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.utils.BindableViewHolder;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.V;
import me.grishka.appkit.views.UsableRecyclerView;

public abstract class BaseStatusListFragment<T extends DisplayItemsParent> extends MastodonRecyclerFragment<T> implements PhotoViewerHost, ScrollableToTop, StatusDisplayItem.Callbacks, /* MOSHIDON: */IsOnTop, HasFab, ProvidesAssistContent.ProvidesWebUri{
	protected ArrayList<StatusDisplayItem> displayItems=new ArrayList<>();
	protected DisplayItemsAdapter adapter;
	protected String accountID;
	protected PhotoViewer currentPhotoViewer;
	protected HashMap<String, Account> knownAccounts=new HashMap<>();
	protected HashMap<String, Relationship> relationships=new HashMap<>();
	protected Rect tmpRect=new Rect();
	protected TypedObjectPool<MediaGridStatusDisplayItem.GridItemType, MediaAttachmentViewController> attachmentViewsPool=new TypedObjectPool<>(this::makeNewMediaAttachmentView);
	protected HashMap<String, Status> knownStatuses=new HashMap<>();
	protected HashSet<APIRequest<?>> requestsToCancelWhenListClears=new HashSet<>();
	private final NestedQuoteLoader nestedQuoteLoader=new NestedQuoteLoader(knownStatuses);
	private final RelationshipLoader relationshipLoader=new RelationshipLoader(relationships);
	private final HashSet<APIRequest<?>> activeRelationshipRequests=new HashSet<>();
	private SpringAnimation listShakeAnimation;
	private StatusListItemDecoration statusListItemDecoration;
	private final PostSeparationPolicy.AlternatingPostParityTracker postParityTracker=new PostSeparationPolicy.AlternatingPostParityTracker();
	private final PostSeparationEventListener postSeparationEventListener=new PostSeparationEventListener();
	private boolean postSeparationListenerRegistered;
	private final RecyclerView.AdapterDataObserver postBlocksAdapterObserver=new RecyclerView.AdapterDataObserver(){
		private void markDirty(){
			if(statusListItemDecoration!=null)
				statusListItemDecoration.markPostBlocksDirty();
		}

		@Override
		public void onChanged(){
			markDirty();
		}

		@Override
		public void onItemRangeChanged(int positionStart, int itemCount){
			markDirty();
		}

		@Override
		public void onItemRangeInserted(int positionStart, int itemCount){
			markDirty();
		}

		@Override
		public void onItemRangeRemoved(int positionStart, int itemCount){
			markDirty();
		}

		@Override
		public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount){
			markDirty();
		}
	};
	private RecyclerView.Adapter<?> postBlocksObservedAdapter;

	// MOSHIDON: truly fabulous
	protected ImageButton fab;
	protected int scrollDiff = 0;
	protected boolean currentlyScrolling;

	// MOSHIDON: maxID stuff, I don't know why we have it :D
	protected String maxID;

	public BaseStatusListFragment(){
		super(20);

		// MOSHIDON: fabulous
		if (wantsComposeButton()) setListLayoutId(R.layout.recycler_fragment_with_fab);
	}

	// MOSHIDON: fabulous part 2
	protected boolean wantsComposeButton() {
		return false;
	}

	// MOSHIDON: fabulous part 3
	@Override
	public @Nullable View getFab() {
		if (getParentFragment() instanceof HasFab l) return l.getFab();
		else return fab;
	}

	// MOSHIDON: I thought it'd be less fabulous
	public boolean onFabLongClick(View v) {
		return UiUtils.pickAccountForCompose(getActivity(), accountID);
	}

	// MOSHIDON:
	@Override
	public void showFab() {
		View fab = getFab();
		if (fab == null || fab.getVisibility() == View.VISIBLE) return;
		fab.setVisibility(View.VISIBLE);
		TranslateAnimation animate = new TranslateAnimation(
				0,
				0,
				fab.getHeight() * 2,
				0);
		animate.setDuration(300);
		fab.startAnimation(animate);
	}

	// MOSHIDON:
	public boolean isScrolling() {
		return currentlyScrolling;
	}

	// MOSHIDON:
	@Override
	public void hideFab() {
		View fab = getFab();
		if (fab == null || fab.getVisibility() != View.VISIBLE) return;
		TranslateAnimation animate = new TranslateAnimation(
				0,
				0,
				0,
				fab.getHeight() * 2);
		animate.setDuration(300);
		fab.startAnimation(animate);
		fab.setVisibility(View.INVISIBLE);
		scrollDiff = 0;
	}

	// MOSHIDON:
	public void onFabClick(View v){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), ComposeFragment.class, args);
	}


	// MOSHIDON:
	@Override
	public void onProvideAssistContent(AssistContent assistContent) {
		assistContent.setWebUri(getWebUri(getSession().getInstanceUri().buildUpon()));
	}

	// MOSHIDON: is it on top?
	@Override
	public boolean isOnTop() {
		return isRecyclerViewOnTop(list);
	}

	// MOSHIDON: maxID shenanigans
	protected boolean applyMaxID(List<Status> result){
		boolean empty=result.isEmpty();
		if(!empty) maxID=result.get(result.size()-1).id;
		return !empty;
	}


	private static final Object EXPAND_TOGGLE_PAYLOAD=new Object();

	// MAMMUT: phase 2 port from upstream master — collapsible long posts
	@Override
	public void onEnableExpandable(TextStatusDisplayItem.Holder holder, boolean expandable){
		TextStatusDisplayItem item=holder.getItem();
		if(item==null || item.status==null)
			return;
		Status s=item.status.getContentStatus();
		if(s.textExpandable!=expandable && list!=null)
			s.textExpandable=expandable;
	}

	// MAMMUT: phase 2 port from upstream master
	@Override
	public void onToggleExpanded(Status status, String itemID){
		if(status==null)
			return;
		Status contentStatus=status.getContentStatus();
		contentStatus.textExpanded=!contentStatus.textExpanded;
		if(itemID!=null)
			notifyItemChangedWithinStatus(itemID, TextStatusDisplayItem.class);
	}

	@Override
	public void onToggleExpanded(TextStatusDisplayItem.Holder holder){
		TextStatusDisplayItem item=holder.getItem();
		if(item==null || item.status==null)
			return;
		Status contentStatus=item.status.getContentStatus();
		contentStatus.textExpanded=!contentStatus.textExpanded;
		holder.applyExpandedState();
		int index=findDisplayItemIndex(displayItems, item);
		if(index>=0){
			adapter.notifyItemChanged(index, EXPAND_TOGGLE_PAYLOAD);
		}else if(item.parentID!=null){
			notifyItemChangedWithinStatus(item.parentID, TextStatusDisplayItem.class);
		}
		if(list!=null)
			list.invalidateItemDecorations();
	}

	static int findDisplayItemIndex(List<StatusDisplayItem> items, StatusDisplayItem target){
		if(items==null || target==null)
			return -1;
		for(int i=0; i<items.size(); i++){
			if(items.get(i)==target)
				return i;
		}
		return -1;
	}

	// MAMMUT: phase 2 port from upstream master — notifies only items of the given type within one status' block
	private <I extends StatusDisplayItem> void notifyItemChangedWithinStatus(String id, Class<I> type){
		boolean encounteredParent=false;
		for(int i=0; i<displayItems.size(); i++){
			StatusDisplayItem item=displayItems.get(i);
			boolean idEquals=id.equals(item.parentID);
			if(!encounteredParent && idEquals) encounteredParent=true; // reached top of the parent
			else if(encounteredParent && !idEquals) break; // passed by bottom of the parent
			if(idEquals && type.isInstance(item)){
				adapter.notifyItemChanged(i);
				return;
			}
		}
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		// MAMMUT: disable appkit's built-in title marquee when toolbarMarquee is turned off
		if(!GlobalUserPreferences.toolbarMarquee){
			setTitleMarqueeEnabled(false);
			setSubtitleMarqueeEnabled(false);
		}
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.N)
			setRetainInstance(true);
		if(!postSeparationListenerRegistered){
			E.register(postSeparationEventListener);
			postSeparationListenerRegistered=true;
		}
	}

	@Override
	public void onDestroy(){
		if(postSeparationListenerRegistered){
			E.unregister(postSeparationEventListener);
			postSeparationListenerRegistered=false;
		}
		super.onDestroy();
	}

	@Override
	protected RecyclerView.Adapter getAdapter(){
		return adapter=new DisplayItemsAdapter();
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		accountID=getArguments().getString("account");
		for(StatusDisplayItem item:displayItems){
			item.context=activity;
		}
	}

	@Override
	public void onAppendItems(List<T> items){
		super.onAppendItems(items);
		for(T s:items){
			addAccountToKnown(s);
		}
		postprocessNewlyLoadedStatuses(items);
		ArrayList<StatusDisplayItem> addedItems=new ArrayList<>();
		for(T s:items){
			if(!shouldIncludeItemInList(s))
				continue;
			List<StatusDisplayItem> newItems=buildDisplayItems(s);
			addedItems.addAll(newItems);
			displayItems.addAll(newItems);
		}
		if(!addedItems.isEmpty()){
			onDisplayItemsAdded(addedItems);
			populateNestedQuotes(addedItems);
		}
		loadRelationships(items.stream().map(DisplayItemsParent::getAccountID).filter(Objects::nonNull).collect(Collectors.toSet()));
	}

	@Override
	public void onClearItems(){
		super.onClearItems();
		displayItems.clear();
		onDisplayItemsCleared();
		knownStatuses.clear();
		nestedQuoteLoader.clear();
		postParityTracker.clear();
		if(statusListItemDecoration!=null)
			statusListItemDecoration.markPostBlocksDirty();
		cancelRelationshipRequests();
		for(APIRequest<?> req:requestsToCancelWhenListClears){
			req.cancel();
		}
		requestsToCancelWhenListClears.clear();
	}

	@Override
	public void updateList(){
		if(statusListItemDecoration!=null)
			statusListItemDecoration.markPostBlocksDirty();
		super.updateList();
	}

	@FunctionalInterface
	interface RangeInsertNotifier{
		void onItemRangeInserted(int positionStart, int itemCount);
	}

	interface RangeChangeNotifier{
		void notifyItemRangeChanged(int positionStart, int itemCount);
		void notifyItemRangeInserted(int positionStart, int itemCount);
		void notifyItemRangeRemoved(int positionStart, int itemCount);
	}

	@FunctionalInterface
	protected interface RangeReplacedCallback{
		void onRangeReplaced(int start, int oldSize, int newSize);
	}

	static boolean rebindDisplayItemsForParent(
			List<StatusDisplayItem> displayItems,
			String parentID,
			Supplier<List<StatusDisplayItem>> itemBuilder,
			boolean replaceAll,
			@Nullable Consumer<List<? extends StatusDisplayItem>> onItemsRemoved,
			@Nullable Consumer<List<? extends StatusDisplayItem>> onItemsAdded,
			@Nullable RangeReplacedCallback beforeNotify,
			RangeChangeNotifier notifier){
		if(parentID==null)
			return false;
		boolean matched=false;
		int i=0;
		while(i<displayItems.size()){
			if(parentID.equals(displayItems.get(i).parentID)){
				int start=i;
				while(i<displayItems.size() && parentID.equals(displayItems.get(i).parentID)){
					i++;
				}
				int oldSize=i-start;
				List<StatusDisplayItem> subList=displayItems.subList(start, i);
				if(onItemsRemoved!=null)
					onItemsRemoved.accept(subList);
				subList.clear();
				List<StatusDisplayItem> newItems=itemBuilder.get();
				subList.addAll(newItems);
				if(onItemsAdded!=null)
					onItemsAdded.accept(newItems);
				int newSize=newItems.size();
				if(beforeNotify!=null)
					beforeNotify.onRangeReplaced(start, oldSize, newSize);
				if(oldSize==newSize){
					notifier.notifyItemRangeChanged(start, newSize);
				}else if(oldSize<newSize){
					notifier.notifyItemRangeChanged(start, oldSize);
					notifier.notifyItemRangeInserted(start+oldSize, newSize-oldSize);
				}else{
					notifier.notifyItemRangeChanged(start, newSize);
					notifier.notifyItemRangeRemoved(start+newSize, oldSize-newSize);
				}
				matched=true;
				if(!replaceAll)
					return true;
				i=start+newSize;
			}else{
				i++;
			}
		}
		return matched;
	}

	protected boolean rebindDisplayItemsForParent(String parentID, Supplier<List<StatusDisplayItem>> itemBuilder){
		return rebindDisplayItemsForParent(parentID, itemBuilder, false, null);
	}

	protected boolean rebindDisplayItemsForParent(
			String parentID,
			Supplier<List<StatusDisplayItem>> itemBuilder,
			boolean replaceAll,
			@Nullable RangeReplacedCallback beforeNotify){
		return rebindDisplayItemsForParent(
				displayItems,
				parentID,
				itemBuilder,
				replaceAll,
				this::onDisplayItemsRemoved,
				this::onDisplayItemsAdded,
				beforeNotify,
				new RangeChangeNotifier(){
					@Override
					public void notifyItemRangeChanged(int positionStart, int itemCount){
						adapter.notifyItemRangeChanged(positionStart, itemCount);
					}

					@Override
					public void notifyItemRangeInserted(int positionStart, int itemCount){
						adapter.notifyItemRangeInserted(positionStart, itemCount);
					}

					@Override
					public void notifyItemRangeRemoved(int positionStart, int itemCount){
						adapter.notifyItemRangeRemoved(positionStart, itemCount);
					}
				}
		);
	}

	static <T> ArrayList<StatusDisplayItem> batchPrependDisplayItems(
			List<T> items,
			List<StatusDisplayItem> displayItems,
			Predicate<T> shouldInclude,
			Function<T, List<StatusDisplayItem>> buildItems,
			Consumer<List<StatusDisplayItem>> onItemsAdded,
			boolean notify,
			RangeInsertNotifier notifier){
		ArrayList<StatusDisplayItem> addedItems=new ArrayList<>();
		for(T s:items){
			if(!shouldInclude.test(s))
				continue;
			addedItems.addAll(buildItems.apply(s));
		}
		if(!addedItems.isEmpty()){
			displayItems.addAll(0, addedItems);
			onItemsAdded.accept(addedItems);
			if(notify)
				notifier.onItemRangeInserted(0, addedItems.size());
		}
		return addedItems;
	}

	protected void prependItems(List<T> items, boolean notify){
		data.addAll(0, items);
		for(T s:items){
			addAccountToKnown(s);
		}
		postprocessNewlyLoadedStatuses(items);
		batchPrependDisplayItems(
				items,
				displayItems,
				this::shouldIncludeItemInList,
				this::buildDisplayItems,
				addedItems->{
					onDisplayItemsAdded(addedItems);
					populateNestedQuotes(addedItems);
				},
				notify,
				(positionStart, itemCount)->adapter.notifyItemRangeInserted(positionStart, itemCount)
		);
		loadRelationships(items.stream().map(DisplayItemsParent::getAccountID).filter(Objects::nonNull).collect(Collectors.toSet()));
	}

	protected void onDisplayItemsAdded(List<? extends StatusDisplayItem> items){}

	protected void onDisplayItemsRemoved(List<? extends StatusDisplayItem> items){}

	protected void onDisplayItemsCleared(){}

	protected void postprocessNewlyLoadedStatuses(List<T> items){
		for(T item:items){
			Status status=asStatus(item);
			if(status!=null){
				knownStatuses.put(status.id, status);
				if(status.quote!=null && status.quote.quotedStatus!=null)
					knownStatuses.put(status.quote.quotedStatus.id, status.quote.quotedStatus);
			}
		}
	}

	protected void populateNestedQuotes(List<StatusDisplayItem> items){
		nestedQuoteLoader.populate(items, this::rebindNestedQuoteItem, this::dispatchNestedQuoteChunk);
	}

	private void rebindNestedQuoteItem(NestedQuoteStatusDisplayItem nq){
		StatusDisplayItem.Holder<NestedQuoteStatusDisplayItem> holder=findHolderForItem(nq);
		if(holder!=null)
			holder.rebind();
	}

	private void dispatchNestedQuoteChunk(List<String> chunk, int generation){
		boolean[] completed=new boolean[1];
		GetStatusesByIDs req=new GetStatusesByIDs(chunk);
		req.setCallback(new Callback<>(){
			@Override
			public void onSuccess(List<Status> result){
				completed[0]=true;
				requestsToCancelWhenListClears.remove(req);
				nestedQuoteLoader.onChunkSuccess(chunk, result, generation, BaseStatusListFragment.this::rebindNestedQuoteItem);
			}

			@Override
			public void onError(ErrorResponse error){
				completed[0]=true;
				requestsToCancelWhenListClears.remove(req);
				nestedQuoteLoader.onChunkError(chunk, generation);
			}
		});
		requestsToCancelWhenListClears.add(req);
		req.exec(accountID);
		if(completed[0])
			requestsToCancelWhenListClears.remove(req);
	}

	static final int NESTED_QUOTE_BATCH_SIZE=40;

	static final class NestedQuoteLoader{
		@FunctionalInterface
		interface ChunkDispatcher{
			void dispatch(List<String> chunk, int generation);
		}

		private final Map<String, Status> knownStatuses;
		private final HashMap<String, Set<NestedQuoteStatusDisplayItem>> inFlightWaiters=new HashMap<>();
		private int generation;

		NestedQuoteLoader(Map<String, Status> knownStatuses){
			this.knownStatuses=knownStatuses;
		}

		void populate(List<StatusDisplayItem> items, Consumer<NestedQuoteStatusDisplayItem> onResolved, ChunkDispatcher dispatcher){
			if(items==null || items.isEmpty())
				return;
			LinkedHashSet<String> idsToFetch=new LinkedHashSet<>();
			collectNestedQuotes(items, onResolved, idsToFetch);
			if(idsToFetch.isEmpty())
				return;
			ArrayList<String> idList=new ArrayList<>(idsToFetch);
			int requestGeneration=generation;
			for(int i=0;i<idList.size();i+=NESTED_QUOTE_BATCH_SIZE){
				List<String> chunk=new ArrayList<>(idList.subList(i, Math.min(idList.size(), i+NESTED_QUOTE_BATCH_SIZE)));
				dispatcher.dispatch(chunk, requestGeneration);
			}
		}

		private void collectNestedQuotes(List<StatusDisplayItem> items, Consumer<NestedQuoteStatusDisplayItem> onResolved, LinkedHashSet<String> idsToFetch){
			for(StatusDisplayItem item:items){
				if(item instanceof NestedQuoteStatusDisplayItem nq && nq.status==null && nq.statusID!=null){
					Status status=knownStatuses.get(nq.statusID);
					if(status!=null){
						nq.status=status;
						if(nq.quote!=null)
							nq.quote.quotedStatus=status;
						onResolved.accept(nq);
					}else{
						Set<NestedQuoteStatusDisplayItem> waiters=inFlightWaiters.get(nq.statusID);
						if(waiters!=null){
							waiters.add(nq);
						}else{
							waiters=new LinkedHashSet<>();
							waiters.add(nq);
							inFlightWaiters.put(nq.statusID, waiters);
							idsToFetch.add(nq.statusID);
						}
					}
				}else if(item instanceof SpoilerStatusDisplayItem spoiler){
					collectNestedQuotes(spoiler.contentItems, onResolved, idsToFetch);
				}
			}
		}

		void onChunkSuccess(List<String> chunk, @Nullable List<Status> result, int requestGeneration, Consumer<NestedQuoteStatusDisplayItem> onResolved){
			if(requestGeneration!=generation)
				return;
			if(result!=null){
				for(Status s:result){
					if(s!=null && s.id!=null)
						knownStatuses.put(s.id, s);
				}
			}
			for(String id:chunk){
				Set<NestedQuoteStatusDisplayItem> waiters=inFlightWaiters.remove(id);
				if(waiters==null)
					continue;
				Status resolved=knownStatuses.get(id);
				if(resolved==null)
					continue;
				for(NestedQuoteStatusDisplayItem nq:waiters){
					if(nq.status==null){
						nq.status=resolved;
						if(nq.quote!=null)
							nq.quote.quotedStatus=resolved;
						onResolved.accept(nq);
					}
				}
			}
		}

		void onChunkError(List<String> chunk, int requestGeneration){
			if(requestGeneration!=generation)
				return;
			for(String id:chunk){
				inFlightWaiters.remove(id);
			}
		}

		void clear(){
			generation++;
			inFlightWaiters.clear();
		}

		int inFlightIdCount(){
			return inFlightWaiters.size();
		}
	}

	protected String getMaxID(){
		// MAMMUT: restored the raw-data cursor from upstream master — the local rewrite commented
		// this out, which made "load more" re-request the first page on every timeline that relies
		// on getMaxID(). View filtering (F1) hides rows in the display list only, so raw data (and
		// therefore this cursor) always stays intact; the `refreshing` guard keeps the original
		// "refresh and see older posts" fix.
		if(refreshing) return null;
		if(maxID!=null) return maxID;
		if(!preloadedData.isEmpty())
			return preloadedData.get(preloadedData.size()-1).getID();
		else if(!data.isEmpty())
			return data.get(data.size()-1).getID();
		else
			return null;
	}

	// MAMMUT: F1 projection hook for per-tab view filters. Subclasses override this to hide
	// statuses from the visible list; the raw status MUST stay in `data` so pagination cursors
	// (see getMaxID()) remain correct and hidden rows can be restored without re-fetching.
	protected boolean shouldIncludeItemInList(T item){
		return true;
	}

	protected abstract List<StatusDisplayItem> buildDisplayItems(T s);
	protected abstract void addAccountToKnown(T s);
	protected abstract Status asStatus(T s);

	@Override
	protected void onHidden(){
		super.onHidden();
		clearListSelectorHighlight();
		// Clear any loaded images from the list to make it possible for the GC to deallocate them.
		// The delay avoids blank image views showing up in the app switcher.
		content.postDelayed(()->{
			if(!isHidden())
				return;
			imgLoader.deactivate();
			UsableRecyclerView list=(UsableRecyclerView) this.list;
			for(int i=0; i<list.getChildCount(); i++){
				RecyclerView.ViewHolder holder=list.getChildViewHolder(list.getChildAt(i));
				if(holder instanceof ImageLoaderViewHolder ivh){
					int pos=holder.getAbsoluteAdapterPosition();
					if(pos<0)
						continue;
					for(int j=0;j<list.getImageCountForItem(pos);j++){
						ivh.clearImage(j);
					}
				}
			}
		}, 100);
	}

	@Override
	protected void onShown(){
		super.onShown();
		clearListSelectorHighlight();
		imgLoader.activate();
		refreshPostSeparation();
	}

	protected void refreshPostSeparation(){
		if(statusListItemDecoration!=null){
			statusListItemDecoration.markPostBlocksDirty();
			if(getActivity()!=null)
				statusListItemDecoration.refreshThemeAndPreferences();
		}
		if(list!=null){
			list.invalidateItemDecorations();
			list.invalidate();
		}
	}

	protected boolean supportsPostSeparation(){
		return true;
	}

	protected boolean isSeparablePostItem(StatusDisplayItem item){
		if(item==null)
			return false;
		return switch(item.getType()){
			case GAP,
					ACCOUNT,
					HASHTAG,
					SECTION_HEADER,
					UNROLL_FOOTER,
					CATCH_UP_HEADER,
					CATCH_UP_FOOTER,
					CATCH_UP_PROGRESS,
					CATCH_UP_TIMESTAMP,
					TOP_LINK_HEADER,
					TOP_LINK_EXPAND,
					TOP_LINK_SECTION_HEADER,
					TOP_LINK_DIVIDER -> false;
			default -> true;
		};
	}

	protected boolean shouldSeparatePosts(StatusDisplayItem current, StatusDisplayItem next){
		return supportsPostSeparation()
				&& isSeparablePostItem(current)
				&& isSeparablePostItem(next)
				&& !Objects.equals(current.parentID, next.parentID);
	}

	protected void clearListSelectorHighlight(){
		if(listSelector!=null)
			listSelector.clearHighlight();
		if(list!=null){
			for(int i=0;i<list.getChildCount();i++){
				View child=list.getChildAt(i);
				if(child.isPressed())
					child.setPressed(false);
			}
			list.invalidate();
		}
	}

	@Override
	public void openPhotoViewer(String parentID, Status _status, int attachmentIndex, MediaGridStatusDisplayItem.Holder gridHolder){
		final Status status=_status.getContentStatus();
		currentPhotoViewer=new PhotoViewer(getActivity(), this, status.mediaAttachments, attachmentIndex, status, accountID, new PhotoViewer.Listener(){
			private MediaAttachmentViewController transitioningHolder;

			@Override
			public void setPhotoViewVisibility(int index, boolean visible){
				MediaAttachmentViewController holder=findPhotoViewHolder(index);
				if(holder!=null)
					holder.photo.setAlpha(visible ? 1f : 0f);
			}

			@Override
			public boolean startPhotoViewTransition(int index, @NonNull Rect outRect, @NonNull int[] outCornerRadius){
				MediaAttachmentViewController holder=findPhotoViewHolder(index);
				if(holder!=null && list!=null){
					transitioningHolder=holder;
					View view=transitioningHolder.photo;
					int[] pos={0, 0};
					view.getLocationOnScreen(pos);
					outRect.set(pos[0], pos[1], pos[0]+view.getWidth(), pos[1]+view.getHeight());
					list.setClipChildren(false);
					gridHolder.setClipChildren(false);
					transitioningHolder.view.setElevation(1f);
					int cornerMask=((MediaGridLayout.LayoutParams)holder.view.getLayoutParams()).tile.getRoundCornersMask();
					if((cornerMask & PhotoLayoutHelper.CORNER_TL)!=0)
						outCornerRadius[0]=V.dp(8);
					if((cornerMask & PhotoLayoutHelper.CORNER_TR)!=0)
						outCornerRadius[1]=V.dp(8);
					if((cornerMask & PhotoLayoutHelper.CORNER_BR)!=0)
						outCornerRadius[2]=V.dp(8);
					if((cornerMask & PhotoLayoutHelper.CORNER_BL)!=0)
						outCornerRadius[3]=V.dp(8);
					return true;
				}
				return false;
			}

			@Override
			public void setTransitioningViewTransform(float translateX, float translateY, float scale){
				View view=transitioningHolder.photo;
				view.setTranslationX(translateX);
				view.setTranslationY(translateY);
				view.setScaleX(scale);
				view.setScaleY(scale);
			}

			@Override
			public void endPhotoViewTransition(){
				// fix drawable callback
				Drawable d=transitioningHolder.photo.getDrawable();
				transitioningHolder.photo.setImageDrawable(null);
				transitioningHolder.photo.setImageDrawable(d);

				View view=transitioningHolder.photo;
				view.setTranslationX(0f);
				view.setTranslationY(0f);
				view.setScaleX(1f);
				view.setScaleY(1f);
				transitioningHolder.view.setElevation(0f);
				if(list!=null)
					list.setClipChildren(true);
				gridHolder.setClipChildren(true);
				transitioningHolder=null;
			}

			@Override
			public Drawable getPhotoViewCurrentDrawable(int index){
				MediaAttachmentViewController holder=findPhotoViewHolder(index);
				if(holder!=null)
					return holder.photo.getDrawable();
				return null;
			}

			@Override
			public void photoViewerDismissed(){
				currentPhotoViewer=null;
				gridHolder.itemView.setHasTransientState(false);
			}

			@Override
			public void onRequestPermissions(String[] permissions){
				requestPermissions(permissions, PhotoViewer.PERMISSION_REQUEST);
			}

			private MediaAttachmentViewController findPhotoViewHolder(int index){
				return gridHolder.getViewController(index);
			}
		});
		gridHolder.itemView.setHasTransientState(true);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);

		// MOSHIDON: this is for the sake of the fabulous
		fab=view.findViewById(R.id.fab);

		list.addOnScrollListener(new RecyclerView.OnScrollListener(){
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState){
				if(newState==RecyclerView.SCROLL_STATE_DRAGGING)
					clearListSelectorHighlight();
			}

			@Override
			public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy){
				if(currentPhotoViewer!=null)
					currentPhotoViewer.offsetView(-dx, -dy);

				// MOSHIDON:
				View fab = getFab();
				if (fab!=null && GlobalUserPreferences.autoHideFab && dy != UiUtils.SCROLL_TO_TOP_DELTA) {
					if (dy > 0 && fab.getVisibility() == View.VISIBLE) {
						hideFab();
					} else if (dy < 0 && fab.getVisibility() != View.VISIBLE) {
						if (list.getChildAt(0).getTop() == 0 || scrollDiff > 400) {
							showFab();
							scrollDiff = 0;
						} else {
							scrollDiff += Math.abs(dy);
						}
					}
				}
			}
		});
		statusListItemDecoration=new StatusListItemDecoration();
		list.addItemDecoration(statusListItemDecoration);
		if(adapter!=null){
			if(postBlocksObservedAdapter!=null)
				postBlocksObservedAdapter.unregisterAdapterDataObserver(postBlocksAdapterObserver);
			adapter.registerAdapterDataObserver(postBlocksAdapterObserver);
			postBlocksObservedAdapter=adapter;
		}
		TypedArray ta=getContext().obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
		Drawable defaultSelector=ta.getDrawable(0);
		ta.recycle();
		Drawable roundedSelector=getResources().getDrawable(R.drawable.bg_quote_card_selector, getActivity().getTheme());
		listSelector=new SwitchableSelectorDrawable(defaultSelector, roundedSelector);
		((UsableRecyclerView)list).setSelector(listSelector);

		((UsableRecyclerView)list).setSelectorBoundsProvider(new UsableRecyclerView.SelectorBoundsProvider(){
			private Rect tmpRect=new Rect();

			@Override
			public void getSelectorBounds(View view, Rect outRect){}

			@Override
			public void getSelectorBounds(View view, float x, float y, Rect outRect){
				if(((UsableRecyclerView) list).isIncludeMarginsInItemHitbox()){
					list.getDecoratedBoundsWithMargins(view, outRect);
				}else{
					outRect.set(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
				}
				RecyclerView.ViewHolder holder=list.getChildViewHolder(view);
				if(holder instanceof StatusDisplayItem.Holder<?> sih){
					if(sih.getItem() instanceof StatusDisplayItem sdi && sdi.getType()==StatusDisplayItem.Type.GAP){
						outRect.setEmpty();
						return;
					}
					StatusDisplayItem item=(StatusDisplayItem) sih.getItem();
					String id=sih.getItemID();
					int quoteLeft, quoteRight;
					if(item.fullWidth){
						quoteLeft=V.dp(16);
						quoteRight=list.getWidth()-V.dp(16);
					}else if(view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL){
						quoteLeft=V.dp(16);
						quoteRight=list.getWidth()-V.dp(48+16);
					}else{
						quoteLeft=V.dp(48+16);
						quoteRight=list.getWidth()-V.dp(16);
					}
					if(item.isQuote && x<quoteRight && x>quoteLeft){
						outRect.left=quoteLeft;
						outRect.right=quoteRight;
						boolean wasInsideQuote=false;
						StatusDisplayItem lastQuoteItem=null;
						int lastQuoteBottom=0;
						for(int i=0;i<list.getChildCount();i++){
							View child=list.getChildAt(i);
							holder=list.getChildViewHolder(child);
							if(holder instanceof StatusDisplayItem.Holder<?> sih2){
								String otherID=sih2.getItemID();
								if(Objects.equals(otherID, id)){
									StatusDisplayItem item2=(StatusDisplayItem) sih2.getItem();
									if(item2 instanceof org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem pill && !pill.isVisible())
										continue;
									if(item2.isQuote){
										wasInsideQuote=true;
										lastQuoteItem=item2;
										outRect.top=Math.min(outRect.top, child.getTop());
										lastQuoteBottom=Math.max(lastQuoteBottom, child.getBottom());
										outRect.bottom=Math.max(outRect.bottom, child.getBottom());
									}else if(wasInsideQuote){
										outRect.bottom=child.getTop()-V.dp(QUOTE_GAP_BELOW_CARD_DP);
										lastQuoteItem=null;
										break;
									}
								}
							}
						}
						if(lastQuoteItem!=null){
							outRect.bottom=lastQuoteBottom+V.dp(quoteInnerBottomExtraDp(lastQuoteItem.getType()));
						}
						if(listSelector!=null)
							listSelector.setUseRounded(true);
					}else{
						for(int i=0;i<list.getChildCount();i++){
							View child=list.getChildAt(i);
							holder=list.getChildViewHolder(child);
							if(holder instanceof StatusDisplayItem.Holder<?> sih2){
								String otherID=sih2.getItemID();
								if(otherID.equals(id)){
									list.getDecoratedBoundsWithMargins(child, tmpRect);
									outRect.left=Math.min(outRect.left, tmpRect.left);
									outRect.top=Math.min(outRect.top, tmpRect.top);
									outRect.right=Math.max(outRect.right, tmpRect.right);
									outRect.bottom=Math.max(outRect.bottom, tmpRect.bottom);
								}
							}
						}
						if(listSelector!=null)
							listSelector.setUseRounded(false);
					}
				}
			}
		});
		list.setItemAnimator(new BetterItemAnimator());
		((UsableRecyclerView) list).setIncludeMarginsInItemHitbox(true);
		updateToolbar();

		// MOSHIDON: this is also for the fabulous
		if (wantsComposeButton() && !getArguments().getBoolean("__disable_fab", false)) {
			fab.setVisibility(View.VISIBLE);
			fab.setOnClickListener(this::onFabClick);
			fab.setOnLongClickListener(this::onFabLongClick);
		} else if (fab != null) {
			fab.setVisibility(View.GONE);
		}
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig){
		super.onConfigurationChanged(newConfig);
		updateToolbar();
	}

	private void updateToolbar(){
		Toolbar toolbar=getToolbar();
		if(toolbar==null)
			return;
		toolbar.setOnClickListener(v->scrollToTop());
		toolbar.setNavigationContentDescription(R.string.back);
	}

	public int getMainAdapterOffset(){
		if(list.getAdapter() instanceof MergeRecyclerAdapter mergeAdapter){
			return mergeAdapter.getPositionForAdapter(adapter);
		}
		return 0;
	}

	protected void drawDivider(View child, View bottomSibling, RecyclerView.ViewHolder holder, RecyclerView.ViewHolder siblingHolder, RecyclerView parent, Canvas c, Paint paint){
		GlobalUserPreferences.PostDividerStyle style=statusListItemDecoration!=null
				? statusListItemDecoration.dividerStyle
				: GlobalUserPreferences.PostDividerStyle.NONE;
		boolean isExtraDivider=needDividerForExtraItem(child, bottomSibling, holder, siblingHolder);
		if(style==GlobalUserPreferences.PostDividerStyle.NONE && !isExtraDivider)
			return;

		parent.getDecoratedBoundsWithMargins(child, tmpRect);
		float translationY=child.getTranslationY();
		RecyclerView.LayoutParams lp=(RecyclerView.LayoutParams) child.getLayoutParams();
		float gapTop=child.getBottom()+lp.bottomMargin+translationY;
		float gapBottom=tmpRect.bottom+translationY;
		if(holder instanceof StatusDisplayItem.Holder<?> ih && ih.getItem() instanceof StatusDisplayItem sdi && sdi.isQuote){
			gapTop=Math.min(gapBottom, gapTop+V.dp(quoteFollowupTopOffsetDp(sdi.getType())));
		}
		if(gapBottom<gapTop)
			gapBottom=gapTop;

		if(style==GlobalUserPreferences.PostDividerStyle.BAND && !isExtraDivider && statusListItemDecoration!=null){
			float centerY=(gapTop+gapBottom)/2f;
			float halfBand=statusListItemDecoration.bandHeightPx/2f;
			float bandTop=centerY-halfBand;
			float bandBottom=centerY+halfBand;
			int alpha=Math.round(255*child.getAlpha());
			statusListItemDecoration.bandFillPaint.setAlpha(alpha);
			c.drawRect(0, bandTop, parent.getWidth(), bandBottom, statusListItemDecoration.bandFillPaint);

			Paint edgePaint=statusListItemDecoration.bandEdgePaint;
			edgePaint.setAlpha(alpha);
			float halfEdge=edgePaint.getStrokeWidth()/2f;
			c.drawLine(0, bandTop+halfEdge, parent.getWidth(), bandTop+halfEdge, edgePaint);
			c.drawLine(0, bandBottom-halfEdge, parent.getWidth(), bandBottom-halfEdge, edgePaint);
			return;
		}

		float y=(gapTop+gapBottom)/2f;
		int strokeWidth=Math.max(1, Math.round(paint.getStrokeWidth()));
		if(strokeWidth%2==1){
			y-=0.5f;
		}
		paint.setAlpha(Math.round(255*child.getAlpha()));
		c.drawLine(0, y, parent.getWidth(), y, paint);
	}

	private static float resolveTimelineDividerStrokeWidthPx(Context context){
		TypedArray ta=context.obtainStyledAttributes(new int[]{R.attr.timelineDividerHeight});
		try{
			return ta.getDimension(0, V.dp(0.5f));
		}finally{
			ta.recycle();
		}
	}

	protected boolean needDividerForExtraItem(View child, View bottomSibling, RecyclerView.ViewHolder holder, RecyclerView.ViewHolder siblingHolder){
		return false;
	}

	@Override
	public abstract void onItemClick(String id);

	@Override
	public void onItemClick(String id, boolean quote){
		onItemClick(id);
	}

	public void navigateToStatus(Status status){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("status", Parcels.wrap(status.clone()));
		if(status.inReplyToAccountId!=null && knownAccounts.containsKey(status.inReplyToAccountId))
			args.putParcelable("inReplyToAccount", Parcels.wrap(knownAccounts.get(status.inReplyToAccountId)));
		Nav.go(getActivity(), ThreadFragment.class, args);
	}

	protected void updatePoll(String itemID, Status status, Poll poll){
		if(status.poll!=poll)
			status.poll=poll;
		int firstOptionIndex=-1, footerIndex=-1;
		int i=0;
		for(StatusDisplayItem item:displayItems){
			if(item.parentID.equals(itemID)){
				if(item instanceof PollOptionStatusDisplayItem && firstOptionIndex==-1){
					firstOptionIndex=i;
				}else if(item instanceof PollFooterStatusDisplayItem){
					footerIndex=i;
					break;
				}
			}
			i++;
		}
		if(firstOptionIndex==-1 || footerIndex==-1)
			throw new IllegalStateException("Can't find all poll items in displayItems");
		List<StatusDisplayItem> pollItems=displayItems.subList(firstOptionIndex, footerIndex+1);
		int prevSize=pollItems.size();
		pollItems.clear();
		StatusDisplayItem.buildPollItems(itemID, this, getActivity(), poll, status, pollItems);
		if(prevSize!=pollItems.size()){
			adapter.notifyItemRangeRemoved(firstOptionIndex, prevSize);
			adapter.notifyItemRangeInserted(firstOptionIndex, pollItems.size());
		}else{
			adapter.notifyItemRangeChanged(firstOptionIndex, pollItems.size());
		}
	}

	public void onPollOptionClick(PollOptionStatusDisplayItem.Holder holder){
		Poll poll=holder.getItem().poll;
		Poll.Option option=holder.getItem().option;
		if(poll.selectedOptions==null)
			poll.selectedOptions=new ArrayList<>();
		if(poll.multiple){
			if(poll.selectedOptions.contains(option)){
				poll.selectedOptions.remove(option);
			}else{
				poll.selectedOptions.add(option);
			}
		}else{
			if(poll.selectedOptions.contains(option))
				return;
			if(!poll.selectedOptions.isEmpty()){
				Poll.Option previouslySelected=poll.selectedOptions.get(0);
				poll.selectedOptions.clear();
				for(int i=0;i<list.getChildCount();i++){
					RecyclerView.ViewHolder vh=list.getChildViewHolder(list.getChildAt(i));
					if(vh instanceof PollOptionStatusDisplayItem.Holder otherOption){
						if(otherOption.getItemID().equals(holder.getItemID()) && otherOption.getItem().option==previouslySelected){
							otherOption.updateCheckedState();
							break;
						}
					}
				}
			}
			poll.selectedOptions.add(option);
		}
		holder.updateCheckedState();
		for(int i=0;i<list.getChildCount();i++){
			RecyclerView.ViewHolder vh=list.getChildViewHolder(list.getChildAt(i));
			if(vh instanceof PollFooterStatusDisplayItem.Holder footer){
				if(footer.getItemID().equals(holder.getItemID())){
					footer.rebind();
					break;
				}
			}
		}
	}

	public void onPollToggleResultsClick(PollFooterStatusDisplayItem.Holder holder){
		Status status=holder.getItem().status.getContentStatus();
		status.poll.showResults=!status.poll.showResults;
		String itemID=holder.getItemID();
		if(status.poll.selectedOptions!=null)
			status.poll.selectedOptions.clear();
		int firstOptionIndex=-1, footerIndex=-1;
		int i=0;
		for(StatusDisplayItem item:displayItems){
			if(item.parentID.equals(itemID)){
				if(item instanceof PollOptionStatusDisplayItem optItem){
					if(firstOptionIndex==-1)
						firstOptionIndex=i;
					optItem.showResults=status.poll.showResults;
				}else if(item instanceof PollFooterStatusDisplayItem){
					footerIndex=i;
					break;
				}
			}
			i++;
		}
		if(firstOptionIndex==-1 || footerIndex==-1)
			throw new IllegalStateException("Can't find all poll items in displayItems");
		adapter.notifyItemRangeChanged(firstOptionIndex, status.poll.options.size());
	}

	public void onPollVoteButtonClick(PollFooterStatusDisplayItem.Holder holder){
		Poll poll=holder.getItem().poll;
		submitPollVote(holder.getItemID(), poll.id, poll.selectedOptions.stream().map(opt->poll.options.indexOf(opt)).collect(Collectors.toList()));
	}

	protected void submitPollVote(String parentID, String pollID, List<Integer> choices){
		if(refreshing)
			return;
		new SubmitPollVote(pollID, choices)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Poll result){
						E.post(new PollUpdatedEvent(accountID, result));
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(getActivity());
					}
				})
				.wrapProgress(getActivity(), R.string.loading, true)
				.exec(accountID);
	}

	public void onRevealSpoilerClick(SpoilerStatusDisplayItem.Holder holder){
		Status status=holder.getItem().status;
		SpoilerStatusDisplayItem spoilerItem=holder.getItem();
		if(status.revealedSpoilers.contains(spoilerItem.spoilerType))
			status.revealedSpoilers.remove(spoilerItem.spoilerType);
		else
			status.revealedSpoilers.add(spoilerItem.spoilerType);

		if(status.quote!=null && status.quote.quotedStatus!=null && !status.quote.quotedStatus.revealedSpoilers.isEmpty()){
			for(StatusDisplayItem item:displayItems){
				if(item.parentID.equals(spoilerItem.parentID) && item.isQuote && item instanceof SpoilerStatusDisplayItem quoteSpoilerItem
						&& status.quote.quotedStatus.revealedSpoilers.contains(quoteSpoilerItem.spoilerType)){
					status.quote.quotedStatus.revealedSpoilers.remove(quoteSpoilerItem.spoilerType);
					toggleSpoiler(status.quote.quotedStatus, quoteSpoilerItem);
					break;
				}
			}
		}

		holder.rebind();
		toggleSpoiler(status, spoilerItem);
	}

	private void toggleSpoiler(Status status, SpoilerStatusDisplayItem spoilerItem){
		int index=displayItems.indexOf(spoilerItem);
		if(status.revealedSpoilers.contains(spoilerItem.spoilerType)){
			int itemCount=spoilerItem.contentItems.size();
			displayItems.addAll(index+1, spoilerItem.contentItems);
			if(spoilerItem.spoilerType==Status.SpoilerType.FILTER && spoilerItem.contentItems.get(0) instanceof SpoilerStatusDisplayItem nestedSpoiler
					&& nestedSpoiler.spoilerType==Status.SpoilerType.CONTENT_WARNING && !GlobalUserPreferences.showCWs){
				status.revealedSpoilers.add(Status.SpoilerType.CONTENT_WARNING);
				displayItems.addAll(index+1+itemCount, nestedSpoiler.contentItems);
				itemCount+=nestedSpoiler.contentItems.size();
			}
			adapter.notifyItemRangeInserted(index+1, itemCount);
		}else{
			int itemCount=spoilerItem.contentItems.size();
			if(spoilerItem.contentItems.get(0) instanceof SpoilerStatusDisplayItem nestedSpoiler && status.revealedSpoilers.contains(nestedSpoiler.spoilerType)){
				status.revealedSpoilers.remove(nestedSpoiler.spoilerType);
				itemCount+=nestedSpoiler.contentItems.size();
			}
			displayItems.subList(index+1, index+1+itemCount).clear();
			adapter.notifyItemRangeRemoved(index+1, itemCount);
		}
		list.invalidateItemDecorations();
	}

	public void onGapClick(GapStatusDisplayItem.Holder item){}

	public String getAccountID(){
		return accountID;
	}

	public Relationship getRelationship(String id){
		return relationships.get(id);
	}

	public void putRelationship(String id, Relationship rel){
		relationships.put(id, rel);
		if(rel!=null)
			org.joinmastodon.android.api.FediScrobbleClient.recordRelationship(accountID, id, rel.following);
		onRelationshipsLoaded(id!=null ? Collections.singleton(id) : Collections.emptySet());
	}

	static final int RELATIONSHIP_BATCH_SIZE=40;

	static final class RelationshipLoader{
		@FunctionalInterface
		interface ChunkDispatcher{
			void dispatch(List<String> chunk, int generation);
		}

		@FunctionalInterface
		interface RelationshipRecorder{
			void record(Relationship relationship);
		}

		private final Map<String, Relationship> relationships;
		private final HashSet<String> inFlightIDs=new HashSet<>();
		private int generation;

		RelationshipLoader(Map<String, Relationship> relationships){
			this.relationships=relationships;
		}

		void load(Collection<String> ids, ChunkDispatcher dispatcher){
			if(ids==null || ids.isEmpty())
				return;
			ArrayList<String> toLoad=new ArrayList<>();
			for(String id:ids){
				if(id==null || relationships.containsKey(id) || inFlightIDs.contains(id))
					continue;
				inFlightIDs.add(id);
				toLoad.add(id);
			}
			if(toLoad.isEmpty())
				return;
			int requestGeneration=generation;
			for(int i=0;i<toLoad.size();i+=RELATIONSHIP_BATCH_SIZE){
				if(requestGeneration!=generation)
					return;
				List<String> chunk=new ArrayList<>(toLoad.subList(i, Math.min(toLoad.size(), i+RELATIONSHIP_BATCH_SIZE)));
				dispatcher.dispatch(chunk, requestGeneration);
			}
		}

		@Nullable
		Set<String> onChunkSuccess(List<String> chunk, @Nullable List<Relationship> result, int requestGeneration, @Nullable RelationshipRecorder recorder){
			if(requestGeneration!=generation)
				return null;
			for(String id:chunk){
				inFlightIDs.remove(id);
			}
			if(result==null || result.isEmpty())
				return Collections.emptySet();
			HashSet<String> updatedIDs=new HashSet<>(result.size());
			for(Relationship r:result){
				if(r==null)
					continue;
				relationships.put(r.id, r);
				if(recorder!=null)
					recorder.record(r);
				if(r.id!=null)
					updatedIDs.add(r.id);
			}
			return updatedIDs;
		}

		void onChunkError(List<String> chunk, int requestGeneration){
			if(requestGeneration!=generation)
				return;
			for(String id:chunk){
				inFlightIDs.remove(id);
			}
		}

		void cancel(){
			generation++;
			inFlightIDs.clear();
		}

		int inFlightIdCount(){
			return inFlightIDs.size();
		}

		boolean isInFlight(String id){
			return inFlightIDs.contains(id);
		}
	}

	protected void loadRelationships(Set<String> ids){
		relationshipLoader.load(ids, this::dispatchRelationshipChunk);
	}

	private void dispatchRelationshipChunk(List<String> chunk, int generation){
		boolean[] completed=new boolean[1];
		GetAccountRelationships req=new GetAccountRelationships(chunk);
		req.setCallback(new Callback<>(){
			@Override
			public void onSuccess(List<Relationship> result){
				completed[0]=true;
				activeRelationshipRequests.remove(req);
				Set<String> updatedIDs=relationshipLoader.onChunkSuccess(chunk, result, generation,
						r->org.joinmastodon.android.api.FediScrobbleClient.recordRelationship(accountID, r.id, r.following));
				if(updatedIDs!=null)
					onRelationshipsLoaded(updatedIDs);
			}

			@Override
			public void onError(ErrorResponse error){
				completed[0]=true;
				activeRelationshipRequests.remove(req);
				relationshipLoader.onChunkError(chunk, generation);
			}
		});
		activeRelationshipRequests.add(req);
		req.exec(accountID);
		if(completed[0])
			activeRelationshipRequests.remove(req);
	}

	protected void cancelRelationshipRequests(){
		relationshipLoader.cancel();
		for(APIRequest<?> req:new ArrayList<>(activeRelationshipRequests)){
			req.cancel();
		}
		activeRelationshipRequests.clear();
	}

	protected void loadExtraStatuses(Set<String> ids){

	}

	protected void onRelationshipsLoaded(){}

	protected void onRelationshipsLoaded(Set<String> updatedAccountIDs){
		onRelationshipsLoaded();
	}

	@Nullable
	protected <I extends StatusDisplayItem> I findItemOfType(String id, Class<I> type){
		for(StatusDisplayItem item:displayItems){
			if(item.parentID.equals(id) && type.isInstance(item))
				return type.cast(item);
		}
		return null;
	}

	@Nullable
	protected <I extends StatusDisplayItem, H extends StatusDisplayItem.Holder<I>> H findHolderOfType(String id, Class<H> type){
		if(list==null)
			return null;
		for(int i=0;i<list.getChildCount();i++){
			RecyclerView.ViewHolder holder=list.getChildViewHolder(list.getChildAt(i));
			if(holder instanceof StatusDisplayItem.Holder<?> itemHolder && itemHolder.getItemID().equals(id) && type.isInstance(holder))
				return type.cast(holder);
		}
		return null;
	}

	protected <I extends StatusDisplayItem, H extends StatusDisplayItem.Holder<I>> List<H> findAllHoldersOfType(String id, Class<H> type){
		ArrayList<H> holders=new ArrayList<>();
		if(list==null)
			return holders;
		for(int i=0;i<list.getChildCount();i++){
			RecyclerView.ViewHolder holder=list.getChildViewHolder(list.getChildAt(i));
			if(holder instanceof StatusDisplayItem.Holder<?> itemHolder && itemHolder.getItemID().equals(id) && type.isInstance(holder))
				holders.add(type.cast(holder));
		}
		return holders;
	}

	/** @noinspection unchecked*/
	@Nullable
	protected <I extends StatusDisplayItem> StatusDisplayItem.Holder<I> findHolderForItem(I item){
		if(list==null)
			return null;
		for(int i=0;i<list.getChildCount();i++){
			RecyclerView.ViewHolder holder=list.getChildViewHolder(list.getChildAt(i));
			if(holder instanceof StatusDisplayItem.Holder<?> itemHolder && itemHolder.getItem()==item)
				return (StatusDisplayItem.Holder<I>) itemHolder;
		}
		return null;
	}

	@Override
	public void scrollToTop(){
		smoothScrollRecyclerViewToTop(list);
	}

	protected int getListWidthForMediaLayout(){
		return list.getWidth();
	}

	protected boolean wantsOverlaySystemNavigation(){
		return true;
	}

	protected void onSetFabBottomInset(int inset){

	}

	public boolean isItemEnabled(StatusDisplayItem item){
		return true;
	}

	public ArrayList<StatusDisplayItem> getDisplayItems(){
		return displayItems;
	}

	@Override
	public void onApplyWindowInsets(WindowInsets insets){
		if(Build.VERSION.SDK_INT>=29 && insets.getTappableElementInsets().bottom==0 && wantsOverlaySystemNavigation()){
			list.setPadding(0, 0, 0, insets.getSystemWindowInsetBottom());
			onSetFabBottomInset(insets.getSystemWindowInsetBottom());
			insets=insets.inset(0, 0, 0, insets.getSystemWindowInsetBottom());
		}else{
			onSetFabBottomInset(0);
		}
		super.onApplyWindowInsets(insets);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults){
		if(requestCode==PhotoViewer.PERMISSION_REQUEST && currentPhotoViewer!=null){
			currentPhotoViewer.onRequestPermissionsResult(permissions, grantResults);
		}
	}

	@Override
	public void onPause(){
		super.onPause();
		clearListSelectorHighlight();
		if(currentPhotoViewer!=null)
			currentPhotoViewer.onPause();
	}

	private MediaAttachmentViewController makeNewMediaAttachmentView(MediaGridStatusDisplayItem.GridItemType type){
		return new MediaAttachmentViewController(getActivity(), type);
	}

	public TypedObjectPool<MediaGridStatusDisplayItem.GridItemType, MediaAttachmentViewController> getAttachmentViewsPool(){
		return attachmentViewsPool;
	}

	public void togglePostTranslation(Status status, String itemID){
		switch(status.translationState){
			case LOADING -> {
				return;
			}
			case SHOWN -> {
				status.translationState=Status.TranslationState.HIDDEN;
			}
			case HIDDEN -> {
				if(status.translation!=null){
					status.translationState=Status.TranslationState.SHOWN;
				}else{
					startTranslation(status, itemID);
				}
			}
		}
		updateTranslation(itemID);
	}

	private SwitchableSelectorDrawable listSelector;
	private final ArrayList<APIRequest<?>> activeTranslationRequests=new ArrayList<>();
	private final ArrayList<LibreTranslateClient.TranslationHandle> activeTranslationCalls=new ArrayList<>();
	private final ArrayList<Status> translatingStatuses=new ArrayList<>();

	@Override
	public void onDestroyView(){
		clearListSelectorHighlight();
		if(postBlocksObservedAdapter!=null){
			postBlocksObservedAdapter.unregisterAdapterDataObserver(postBlocksAdapterObserver);
			postBlocksObservedAdapter=null;
		}
		listSelector=null;
		statusListItemDecoration=null;
		cancelActiveTranslations();
		cancelRelationshipRequests();
		super.onDestroyView();
	}

	private void cancelActiveTranslations(){
		for(APIRequest<?> req:new ArrayList<>(activeTranslationRequests))
			req.cancel();
		activeTranslationRequests.clear();
		for(LibreTranslateClient.TranslationHandle call:new ArrayList<>(activeTranslationCalls))
			call.cancel();
		activeTranslationCalls.clear();
		for(Status s:new ArrayList<>(translatingStatuses)){
			if(s.translationState==Status.TranslationState.LOADING)
				s.translationState=Status.TranslationState.HIDDEN;
		}
		translatingStatuses.clear();
	}

	// MAMMUT: smart-hybrid translation — foreign-tagged posts prefer the instance's own
	// translator (e.g. DeepL) and fall back to LibreTranslate on error; untagged or
	// same-language-tagged posts skip the instance endpoint and route directly to
	// LibreTranslate with source="auto" so language detection runs on the actual post text.
	private void startTranslation(Status status, String itemID){
		status.translationState=Status.TranslationState.LOADING;
		if(!translatingStatuses.contains(status))
			translatingStatuses.add(status);
		Status content=status.getContentStatus();
		String target=Locale.getDefault().getLanguage();
		String fallbackUrl=LibreTranslateClient.effectiveUrl(GlobalUserPreferences.translationService, GlobalUserPreferences.libreTranslateUrl);
		String fallbackKey=LibreTranslateClient.effectiveApiKey(GlobalUserPreferences.translationService, GlobalUserPreferences.libreTranslateApiKey);
		boolean publicOrUnlisted=content.visibility==org.joinmastodon.android.model.StatusPrivacy.PUBLIC
				|| content.visibility==org.joinmastodon.android.model.StatusPrivacy.UNLISTED;
		LibreTranslateClient.Route route=LibreTranslateClient.chooseRoute(
				!android.text.TextUtils.isEmpty(content.content), publicOrUnlisted, content.language, target, fallbackUrl!=null);
		if(route==LibreTranslateClient.Route.LIBRETRANSLATE_ONLY){
			translateViaLibreTranslate(status, itemID, content, target, fallbackUrl, fallbackKey);
			return;
		}
		if(route==LibreTranslateClient.Route.NONE){
			failTranslation(status, itemID);
			return;
		}
		APIRequest<?>[] reqHolder=new APIRequest<?>[1];
		reqHolder[0]=new TranslateStatus(content.id, target)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Translation result){
						activeTranslationRequests.remove(reqHolder[0]);
						applyTranslation(status, itemID, result);
					}

					@Override
					public void onError(ErrorResponse error){
						activeTranslationRequests.remove(reqHolder[0]);
						if(getActivity()==null){
							translatingStatuses.remove(status);
							status.translationState=Status.TranslationState.HIDDEN;
							return;
						}
						if(route==LibreTranslateClient.Route.SERVER_THEN_LIBRETRANSLATE && fallbackUrl!=null){
							translateViaLibreTranslate(status, itemID, content, target, fallbackUrl, fallbackKey);
						}else{
							failTranslation(status, itemID);
						}
					}
				})
				.exec(accountID);
		activeTranslationRequests.add(reqHolder[0]);
	}

	private void translateViaLibreTranslate(Status status, String itemID, Status content, String target, String url, String key){
		LibreTranslateClient.TranslationHandle[] callHolder=new LibreTranslateClient.TranslationHandle[1];
		callHolder[0]=LibreTranslateClient.translate(url, key,
				content.content, content.language, target, new Callback<>(){
					@Override
					public void onSuccess(Translation result){
						if(callHolder[0]!=null)
							activeTranslationCalls.remove(callHolder[0]);
						applyTranslation(status, itemID, result);
					}

					@Override
					public void onError(ErrorResponse error){
						if(callHolder[0]!=null)
							activeTranslationCalls.remove(callHolder[0]);
						failTranslation(status, itemID);
					}
				});
		if(callHolder[0]!=null)
			activeTranslationCalls.add(callHolder[0]);
	}

	private void applyTranslation(Status status, String itemID, Translation result){
		translatingStatuses.remove(status);
		status.translation=result;
		status.translationState=Status.TranslationState.SHOWN;
		if(getActivity()==null)
			return;
		updateTranslation(itemID);
	}

	private void failTranslation(Status status, String itemID){
		translatingStatuses.remove(status);
		status.translationState=Status.TranslationState.HIDDEN;
		if(getActivity()==null)
			return;
		updateTranslation(itemID);
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.error)
				.setMessage(R.string.translation_failed)
				.setPositiveButton(R.string.ok, null)
				.show();
	}

	private void updateTranslation(String itemID) {
		if(list==null)
			return;
		TextStatusDisplayItem.Holder text=findHolderOfType(itemID, TextStatusDisplayItem.Holder.class);
		if(text!=null){
			text.updateTranslation(true);
			imgLoader.bindViewHolder((ImageLoaderRecyclerAdapter) list.getAdapter(), text, text.getAbsoluteAdapterPosition());
		}

		SpoilerStatusDisplayItem.Holder spoiler=findHolderOfType(itemID, SpoilerStatusDisplayItem.Holder.class);
		if(spoiler!=null){
			spoiler.rebind();
		}

		MediaGridStatusDisplayItem.Holder media=findHolderOfType(itemID, MediaGridStatusDisplayItem.Holder.class);
		if (media!=null) {
			media.rebind();
		}

		for(int i=0;i<list.getChildCount();i++){
			if(list.getChildViewHolder(list.getChildAt(i)) instanceof PollOptionStatusDisplayItem.Holder item){
				item.rebind();
			}
		}
	}

	public void rebuildAllDisplayItems(){
		displayItems.clear();
		onDisplayItemsCleared();
		for(T item:data){
			if(!shouldIncludeItemInList(item))
				continue;
			List<StatusDisplayItem> newItems=buildDisplayItems(item);
			displayItems.addAll(newItems);
			onDisplayItemsAdded(newItems);
		}
		adapter.notifyDataSetChanged();
	}

	public void maybeShowPreReplySheet(Status status, Runnable proceed){
		Relationship rel=getRelationship(status.account.id);
		if(!GlobalUserPreferences.isOptedOutOfPreReplySheet(GlobalUserPreferences.PreReplySheetType.NON_MUTUAL, status.account, accountID) &&
				!status.account.id.equals(AccountSessionManager.get(accountID).self.id) && rel!=null && !rel.followedBy && status.account.followingCount>=1){
			new NonMutualPreReplySheet(getActivity(), notAgain->{
				GlobalUserPreferences.optOutOfPreReplySheet(GlobalUserPreferences.PreReplySheetType.NON_MUTUAL, notAgain ? null : status.account, accountID);
				proceed.run();
			}, status.account, accountID).show();
		}else if(!GlobalUserPreferences.isOptedOutOfPreReplySheet(GlobalUserPreferences.PreReplySheetType.OLD_POST, null, null) &&
				status.createdAt.isBefore(Instant.now().minus(90, ChronoUnit.DAYS)) && !status.account.id.equals(AccountSessionManager.get(accountID).self.id)){
			new OldPostPreReplySheet(getActivity(), notAgain->{
				if(notAgain)
					GlobalUserPreferences.optOutOfPreReplySheet(GlobalUserPreferences.PreReplySheetType.OLD_POST, null, null);
				proceed.run();
			}, status).show();
		}else{
			proceed.run();
		}
	}

	protected void onModifyItemViewHolder(BindableViewHolder<StatusDisplayItem> holder){}

	public void shakeListView(){
		if(listShakeAnimation!=null)
			listShakeAnimation.cancel();
		SpringAnimation anim=new SpringAnimation(list, DynamicAnimation.TRANSLATION_X, 0);
		anim.setStartVelocity(V.dp(-500));
		anim.getSpring().setStiffness(500).setDampingRatio(SpringForce.DAMPING_RATIO_LOW_BOUNCY);
		listShakeAnimation=anim;
		anim.addEndListener((animation, canceled, value, velocity)->listShakeAnimation=null);
		anim.start();
	}

	public void retryFailedImages(){
		imgLoader.retryFailedRequests();
	}

	public void removeDisplayItem(StatusDisplayItem item){
		int index=displayItems.indexOf(item);
		if(index==-1)
			return;
		displayItems.remove(index);
		onDisplayItemsRemoved(Collections.singletonList(item));
		adapter.notifyItemRemoved(index);
	}

	@Override
	public void refresh(){
		super.refresh();
	}

	protected class DisplayItemsAdapter extends UsableRecyclerView.Adapter<BindableViewHolder<StatusDisplayItem>> implements ImageLoaderRecyclerAdapter{

		public DisplayItemsAdapter(){
			super(imgLoader);
		}

		@NonNull
		@Override
		public BindableViewHolder<StatusDisplayItem> onCreateViewHolder(@NonNull ViewGroup parent, int viewType){
			BindableViewHolder<StatusDisplayItem> holder=(BindableViewHolder<StatusDisplayItem>) StatusDisplayItem.createViewHolder(org.joinmastodon.android.ui.displayitems.StatusDisplayItem.Type.values()[viewType & (~0x80000000)], getActivity(), parent, BaseStatusListFragment.this);
			onModifyItemViewHolder(holder);
			return holder;
		}

		@Override
		public void onBindViewHolder(BindableViewHolder<StatusDisplayItem> holder, int position){
			holder.bind(displayItems.get(position));
			super.onBindViewHolder(holder, position);
		}

		@Override
		public int getItemCount(){
			return displayItems.size();
		}

		@Override
		public int getItemViewType(int position){
			return displayItems.get(position).getType().ordinal() | 0x80000000;
		}

		@Override
		public int getImageCountForItem(int position){
			return displayItems.get(position).getImageCount();
		}

		@Override
		public ImageLoaderRequest getImageRequest(int position, int image){
			return displayItems.get(position).getImageRequest(image);
		}
	}

	public class PostSeparationEventListener{
		@Subscribe
		public void onStatusDisplaySettingsChanged(StatusDisplaySettingsChangedEvent ev){
			refreshPostSeparation();
		}
	}

	static final int QUOTE_INNER_START_PADDING_DP=18;
	static final int QUOTE_INNER_END_PADDING_DP=16;
	static final int QUOTE_HEADER_TOP_MARGIN_DP=10;
	static final int QUOTE_GAP_BELOW_CARD_DP=10;

	static int quoteInnerBottomExtraDp(@NonNull StatusDisplayItem.Type lastQuoteType){
		return switch(lastQuoteType){
			case TEXT, CARD_COMPACT, CARD_LARGE, MEDIA_GRID, AUDIO -> 8;
			case FILE -> 2;
			default -> 16;
		};
	}

	static int quoteFollowupTopOffsetDp(@NonNull StatusDisplayItem.Type lastQuoteType){
		return quoteInnerBottomExtraDp(lastQuoteType)+QUOTE_GAP_BELOW_CARD_DP;
	}

	private static boolean isInvisibleFediScrobblePill(@Nullable StatusDisplayItem item){
		return item instanceof org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem pill && !pill.isVisible();
	}

	@Nullable
	static StatusDisplayItem findPreviousVisibleDisplayItem(@NonNull List<StatusDisplayItem> items, int itemIndex){
		for(int i=itemIndex-1; i>=0; i--){
			if(i>=items.size())
				continue;
			StatusDisplayItem candidate=items.get(i);
			if(!isInvisibleFediScrobblePill(candidate))
				return candidate;
		}
		return null;
	}

	@Nullable
	static StatusDisplayItem findNextVisibleDisplayItem(@NonNull List<StatusDisplayItem> items, int itemIndex){
		for(int i=itemIndex+1; i<items.size(); i++){
			if(i<0)
				continue;
			StatusDisplayItem candidate=items.get(i);
			if(!isInvisibleFediScrobblePill(candidate))
				return candidate;
		}
		return null;
	}

	static int computeQuoteFollowupTopOffsetDp(@NonNull List<StatusDisplayItem> items, int itemIndex){
		if(itemIndex<=0 || itemIndex>=items.size())
			return 0;
		StatusDisplayItem item=items.get(itemIndex);
		if(item.isQuote || isInvisibleFediScrobblePill(item))
			return 0;
		StatusDisplayItem topSibling=findPreviousVisibleDisplayItem(items, itemIndex);
		if(topSibling!=null && topSibling.isQuote && Objects.equals(topSibling.parentID, item.parentID)){
			return quoteFollowupTopOffsetDp(topSibling.getType());
		}
		return 0;
	}

	static int computeTrailingQuoteBottomOffsetDp(@NonNull List<StatusDisplayItem> items, int itemIndex){
		if(itemIndex<0 || itemIndex>=items.size())
			return 0;
		StatusDisplayItem item=items.get(itemIndex);
		if(!item.isQuote)
			return 0;
		StatusDisplayItem nextVisible=findNextVisibleDisplayItem(items, itemIndex);
		if(nextVisible==null || !Objects.equals(nextVisible.parentID, item.parentID)){
			return quoteFollowupTopOffsetDp(item.getType());
		}
		return 0;
	}

	private class StatusListItemDecoration extends RecyclerView.ItemDecoration{
		private final Paint dividerPaint=new Paint();
		private final Paint bandFillPaint=new Paint();
		private final Paint bandEdgePaint=new Paint();
		private final Paint alternatingBgPaint=new Paint();
		private final QuoteCardDrawable quoteBorder=new QuoteCardDrawable(getActivity(), true);
		private final ArrayList<StatusDisplayItem.Holder<?>> itemsTopToBottom=new ArrayList<>();
		private final PostSeparationPolicy.PostBlockCache postBlockCache=new PostSeparationPolicy.PostBlockCache();

		private GlobalUserPreferences.PostDividerStyle dividerStyle=GlobalUserPreferences.PostDividerStyle.NONE;
		private GlobalUserPreferences.PostSpacing postSpacing=GlobalUserPreferences.PostSpacing.DEFAULT;
		private boolean alternatingBackgrounds;
		private int boundaryBottomOffsetPx;
		private int bandHeightPx;
		private int alternatingTintAlpha;

		StatusListItemDecoration(){
			refreshThemeAndPreferences();
		}

		void markPostBlocksDirty(){
			postBlockCache.markDirty();
		}

		void refreshThemeAndPreferences(){
			markPostBlocksDirty();
			Activity activity=getActivity();
			if(activity==null)
				return;
			dividerStyle=GlobalUserPreferences.postDividerStyle!=null
					? GlobalUserPreferences.postDividerStyle
					: GlobalUserPreferences.PostDividerStyle.NONE;
			postSpacing=GlobalUserPreferences.postSpacing!=null
					? GlobalUserPreferences.postSpacing
					: GlobalUserPreferences.PostSpacing.DEFAULT;
			alternatingBackgrounds=GlobalUserPreferences.alternatingPostBackgrounds;

			boundaryBottomOffsetPx=V.dp(PostSeparationPolicy.boundaryBottomOffsetDp(dividerStyle, postSpacing));
			bandHeightPx=V.dp(PostSeparationPolicy.bandHeightDp(dividerStyle));

			dividerPaint.setStyle(Paint.Style.STROKE);
			if(dividerStyle==GlobalUserPreferences.PostDividerStyle.HIGH_CONTRAST){
				dividerPaint.setColor(UiUtils.getThemeColor(activity, R.attr.colorM3Outline));
				dividerPaint.setStrokeWidth(V.dp(2));
			}else{
				dividerPaint.setColor(UiUtils.getThemeColor(activity, R.attr.colorTimelineDivider));
				dividerPaint.setStrokeWidth(resolveTimelineDividerStrokeWidthPx(activity));
			}

			bandFillPaint.setStyle(Paint.Style.FILL);
			bandFillPaint.setColor(UiUtils.getThemeColor(activity, R.attr.colorM3SurfaceVariant));

			bandEdgePaint.setStyle(Paint.Style.STROKE);
			bandEdgePaint.setColor(UiUtils.getThemeColor(activity, R.attr.colorM3OutlineVariant));
			bandEdgePaint.setStrokeWidth(Math.max(1, V.dp(1)));

			alternatingTintAlpha=PostSeparationPolicy.alternatingTintAlpha(GlobalUserPreferences.alternatingPostTintOpacity);
			int alternatingTintColor=PostSeparationPolicy.resolveAlternatingTintColor(
					GlobalUserPreferences.alternatingPostTintTone,
					UiUtils.getThemeColor(activity, R.attr.colorM3OnSurface),
					UiUtils.getThemeColor(activity, R.attr.colorM3Primary),
					UiUtils.getThemeColor(activity, R.attr.colorM3Secondary),
					UiUtils.getThemeColor(activity, R.attr.colorM3Tertiary)
			);
			alternatingBgPaint.setStyle(Paint.Style.FILL);
			alternatingBgPaint.setColor(alternatingTintColor);
			alternatingBgPaint.setAlpha(alternatingTintAlpha);
			quoteBorder.refreshTheme(activity);
		}

		private void syncPostBlocks(){
			postBlockCache.syncIfDirty(
					displayItems,
					supportsPostSeparation(),
					BaseStatusListFragment.this::isSeparablePostItem,
					BaseStatusListFragment.this::shouldSeparatePosts,
					item->item.parentID,
					postParityTracker
			);
		}

		private void drawAlternatingPostBackgrounds(Canvas c, RecyclerView parent){
			if(!supportsPostSeparation() || !alternatingBackgrounds || itemsTopToBottom.isEmpty())
				return;
			if(postBlockCache.isDirty())
				syncPostBlocks();
			if(postBlockCache.isEmpty())
				return;

			int mainOffset=getMainAdapterOffset();
			if(mainOffset<0)
				return;

			String activeBlockKey=null;
			float activeTop=0f;
			float activeBottom=0f;
			float activeAlpha=1f;
			int activeFirstItemIndex=-1;
			int activeLastItemIndex=-1;

			for(int i=0;i<itemsTopToBottom.size();i++){
				StatusDisplayItem.Holder<?> vh=itemsTopToBottom.get(i);
				int adapterPos=vh.getAbsoluteAdapterPosition();
				int itemIndex=adapterPos>=0 ? adapterPos-mainOffset : -1;
				String blockKey=postBlockCache.getBlockKey(itemIndex);
				boolean tinted=blockKey!=null && postParityTracker.isTinted(blockKey);

				if(activeBlockKey!=null && (!tinted || !activeBlockKey.equals(blockKey))){
					drawTintedBlockRect(c, parent, activeBlockKey, activeTop, activeBottom, activeAlpha, activeFirstItemIndex, activeLastItemIndex);
					activeBlockKey=null;
				}

				if(!tinted)
					continue;

				View v=vh.itemView;
				parent.getDecoratedBoundsWithMargins(v, tmpRect);
				float ty=v.getTranslationY();
				RecyclerView.LayoutParams lp=(RecyclerView.LayoutParams) v.getLayoutParams();
				float itemTop=tmpRect.top+ty;
				float itemBottom=v.getBottom()+lp.bottomMargin+ty;

				if(activeBlockKey==null){
					activeBlockKey=blockKey;
					activeTop=itemTop;
					activeBottom=itemBottom;
					activeAlpha=v.getAlpha();
					activeFirstItemIndex=itemIndex;
					activeLastItemIndex=itemIndex;
				}else{
					activeTop=Math.min(activeTop, itemTop);
					activeBottom=Math.max(activeBottom, itemBottom);
					activeFirstItemIndex=Math.min(activeFirstItemIndex, itemIndex);
					activeLastItemIndex=Math.max(activeLastItemIndex, itemIndex);
				}
			}

			if(activeBlockKey!=null){
				drawTintedBlockRect(c, parent, activeBlockKey, activeTop, activeBottom, activeAlpha, activeFirstItemIndex, activeLastItemIndex);
			}
		}

		private void drawTintedBlockRect(Canvas c, RecyclerView parent, String blockKey, float top, float bottom, float alpha, int firstItemIndex, int lastItemIndex){
			if(firstItemIndex>0 && firstItemIndex<postBlockCache.size() && blockKey.equals(postBlockCache.getBlockKey(firstItemIndex-1))){
				top=Math.min(top, 0f);
			}
			if(lastItemIndex>=0 && lastItemIndex+1<postBlockCache.size() && blockKey.equals(postBlockCache.getBlockKey(lastItemIndex+1))){
				bottom=Math.max(bottom, parent.getHeight());
			}
			if(bottom>top){
				alternatingBgPaint.setAlpha(Math.round(alternatingTintAlpha*alpha));
				c.drawRect(0, top, parent.getWidth(), bottom, alternatingBgPaint);
			}
		}

		@Override
		public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state){
			itemsTopToBottom.clear();
			for(int i=0;i<parent.getChildCount();i++){
				View child=parent.getChildAt(i);
				RecyclerView.ViewHolder holder=parent.getChildViewHolder(child);
				if(holder instanceof StatusDisplayItem.Holder<?> ih){
					itemsTopToBottom.add(ih);
				}
			}
			itemsTopToBottom.sort((v1, v2)->Float.compare(v1.itemView.getY(), v2.itemView.getY()));

			drawAlternatingPostBackgrounds(c, parent);

			boolean insideQuote=false;
			int quoteTop=0;
			StatusDisplayItem.Holder<?> quoteStartHolder=null;
			StatusDisplayItem.Holder<?> quoteLastHolder=null;
			boolean isRTL=parent.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
			quoteBorder.setRtl(isRTL);
			for(StatusDisplayItem.Holder<?> vh:itemsTopToBottom){
				StatusDisplayItem item=(StatusDisplayItem) vh.getItem();
				if(isInvisibleFediScrobblePill(item))
					continue;
				if(item.isQuote){
					if(insideQuote && quoteStartHolder!=null){
						StatusDisplayItem firstItem=(StatusDisplayItem) quoteStartHolder.getItem();
						if(!Objects.equals(firstItem.parentID, item.parentID)){
							StatusDisplayItem lastItem=(StatusDisplayItem) quoteLastHolder.getItem();
							int bottom=Math.round(quoteLastHolder.itemView.getY()+quoteLastHolder.itemView.getHeight())
									+V.dp(quoteInnerBottomExtraDp(lastItem.getType()));
							drawQuoteCard(c, parent, firstItem, quoteStartHolder, quoteTop, bottom, isRTL);
							insideQuote=false;
						}
					}
					if(!insideQuote){
						insideQuote=true;
						quoteStartHolder=vh;
						quoteTop=Math.round(vh.itemView.getY());
						if(item.getType()!=StatusDisplayItem.Type.HEADER_COMPACT)
							quoteTop-=V.dp(16);
					}
					quoteLastHolder=vh;
				}else if(insideQuote){
					insideQuote=false;
					StatusDisplayItem firstItem=(StatusDisplayItem) quoteStartHolder.getItem();
					int bottom;
					if(Objects.equals(firstItem.parentID, item.parentID)){
						bottom=Math.round(vh.itemView.getY())-V.dp(QUOTE_GAP_BELOW_CARD_DP);
					}else{
						StatusDisplayItem lastItem=(StatusDisplayItem) quoteLastHolder.getItem();
						bottom=Math.round(quoteLastHolder.itemView.getY()+quoteLastHolder.itemView.getHeight())
								+V.dp(quoteInnerBottomExtraDp(lastItem.getType()));
					}
					drawQuoteCard(c, parent, firstItem, quoteStartHolder, quoteTop, bottom, isRTL);
				}
			}
			if(insideQuote){
				StatusDisplayItem firstItem=(StatusDisplayItem) quoteStartHolder.getItem();
				StatusDisplayItem lastItem=(StatusDisplayItem) quoteLastHolder.getItem();
				int lastAdapterPos=quoteLastHolder.getAbsoluteAdapterPosition();
				int mainOffset=getMainAdapterOffset();
				int lastIndex=(lastAdapterPos>=0 && mainOffset>=0) ? lastAdapterPos-mainOffset : -1;
				int bottom;
				if(computeTrailingQuoteBottomOffsetDp(displayItems, lastIndex)>0){
					bottom=Math.round(quoteLastHolder.itemView.getY()+quoteLastHolder.itemView.getHeight())
							+V.dp(quoteInnerBottomExtraDp(lastItem.getType()));
				}else{
					bottom=parent.getHeight()+V.dp(16);
				}
				drawQuoteCard(c, parent, firstItem, quoteStartHolder, quoteTop, bottom, isRTL);
			}

			for(int i=0;i<parent.getChildCount()-1;i++){
				View child=parent.getChildAt(i);
				View bottomSibling=parent.getChildAt(i+1);
				RecyclerView.ViewHolder holder=parent.getChildViewHolder(child);
				RecyclerView.ViewHolder siblingHolder=parent.getChildViewHolder(bottomSibling);
				if(needDrawDivider(holder, siblingHolder)){
					drawDivider(child, bottomSibling, holder, siblingHolder, parent, c, dividerPaint);
				}
			}
		}

		private void drawQuoteCard(Canvas c, RecyclerView parent, StatusDisplayItem firstItem, StatusDisplayItem.Holder<?> quoteStartHolder, int top, int bottom, boolean isRTL){
			quoteBorder.setAlpha(Math.round(quoteStartHolder.itemView.getAlpha()*255));
			quoteBorder.setShowQuoteMark(firstItem.getType()==StatusDisplayItem.Type.HEADER_COMPACT);
			if(isRTL)
				quoteBorder.setBounds(V.dp(16), top, parent.getWidth()-V.dp(firstItem.fullWidth ? 16 : 48+16), bottom);
			else
				quoteBorder.setBounds(firstItem.fullWidth ? V.dp(16) : V.dp(48+16), top, parent.getWidth()-V.dp(16), bottom);
			quoteBorder.draw(c);
		}

		@Override
		public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state){
			RecyclerView.ViewHolder holder=parent.getChildViewHolder(view);
			if(holder instanceof StatusDisplayItem.Holder<?> ih && ih.getItem() instanceof StatusDisplayItem item){
				int adapterPos=ih.getAbsoluteAdapterPosition();
				int mainOffset=getMainAdapterOffset();
				int itemIndex=(adapterPos>=0 && mainOffset>=0) ? adapterPos-mainOffset : -1;

				if(item.isQuote){
					boolean isRTL=parent.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;
					outRect.left=V.dp(isRTL ? QUOTE_INNER_END_PADDING_DP : QUOTE_INNER_START_PADDING_DP);
					outRect.right=V.dp(isRTL ? QUOTE_INNER_START_PADDING_DP : QUOTE_INNER_END_PADDING_DP);
					if(item.getType()==StatusDisplayItem.Type.HEADER_COMPACT){
						outRect.top=V.dp(QUOTE_HEADER_TOP_MARGIN_DP);
					}
					int trailingBottomDp=computeTrailingQuoteBottomOffsetDp(displayItems, itemIndex);
					if(trailingBottomDp>0){
						outRect.bottom+=V.dp(trailingBottomDp);
					}
				}else{
					// Apply quote bottom padding + gap as top offset on the first visible item
					// after a quote in the same post (including fullWidth footers) to avoid
					// breaking spoiler transitions.
					int followupTopDp=computeQuoteFollowupTopOffsetDp(displayItems, itemIndex);
					if(followupTopDp>0){
						outRect.top=V.dp(followupTopDp);
					}
				}

				if(supportsPostSeparation() && boundaryBottomOffsetPx>0){
					if(itemIndex>=0 && itemIndex<displayItems.size()-1){
						StatusDisplayItem curr=displayItems.get(itemIndex);
						StatusDisplayItem next=displayItems.get(itemIndex+1);
						if(shouldSeparatePosts(curr, next)){
							outRect.bottom+=boundaryBottomOffsetPx;
						}
					}
				}
			}
		}

		private boolean needDrawDivider(RecyclerView.ViewHolder holder, RecyclerView.ViewHolder siblingHolder){
			if(needDividerForExtraItem(holder.itemView, siblingHolder.itemView, holder, siblingHolder))
				return true;
			if(dividerStyle==GlobalUserPreferences.PostDividerStyle.NONE)
				return false;
			if(holder instanceof StatusDisplayItem.Holder<?> ih && siblingHolder instanceof StatusDisplayItem.Holder<?> sh){
				// Do not draw dividers between hashtag and/or account rows
				if((ih instanceof HashtagStatusDisplayItem.Holder || ih instanceof AccountStatusDisplayItem.Holder) && (sh instanceof HashtagStatusDisplayItem.Holder || sh instanceof AccountStatusDisplayItem.Holder))
					return false;
				if(ih.getItem() instanceof StatusDisplayItem curr && sh.getItem() instanceof StatusDisplayItem next){
					return shouldSeparatePosts(curr, next);
				}
				return !ih.getItemID().equals(sh.getItemID()) && ih.getItem() instanceof StatusDisplayItem sdi && sdi.getType()!=StatusDisplayItem.Type.GAP;
			}
			return false;
		}
	}
}
