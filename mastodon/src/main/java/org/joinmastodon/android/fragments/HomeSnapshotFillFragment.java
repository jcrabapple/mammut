package org.joinmastodon.android.fragments;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.timelines.GetHomeTimeline;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.views.CatchUpCardDecoration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import androidx.annotation.PluralsRes;
import androidx.annotation.StringRes;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

/**
 * MAMMUT: Shared base fragment for bounded Home timeline snapshot views
 * ({@link CatchUpFragment} and {@link TopLinksFragment}). Owns the sequential
 * backward fill loop, raw cursor tracking, cap trimming, error recovery,
 * extension paging, and shared {@link StatusListFragment} plumbing.
 */
public abstract class HomeSnapshotFillFragment extends StatusListFragment{
	protected static final int PAGE_SIZE=40;

	protected CatchUpCardDecoration cardDecoration;
	/**
	 * Fill/pagination/marker state machine (R4 F3/F4/F5/F9/F10). Replaced on every
	 * fill; every cursor, stop-reason and marker decision lives in {@link CatchUpFill}
	 * so the transitions are unit-testable without Android.
	 */
	protected CatchUpFill.State fill=CatchUpFill.initialState();
	protected long cutoff;
	protected boolean extended; // the user left the window via "Load older posts"
	protected boolean fillRunning, extensionRunning;
	protected Runnable pendingRetry; // resumes paging from the last cursor after an inline error
	protected Runnable emptyPrimaryAction;

	protected TextView loadingStatus;
	protected ProgressBar loadingProgress;

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		// Cards replace divider lines here: each group is its own surface, and a divider
		// drawn at a card boundary floats in the gap between them. Clear every decoration
		// the base fragment installed rather than matching one by class name — a divider
		// that survives this call is drawn between cards with nothing to explain it.
		while(list.getItemDecorationCount()>0)
			list.removeItemDecorationAt(0);
		cardDecoration=new CatchUpCardDecoration(view.getContext());
		list.addItemDecoration(cardDecoration);
		// MAMMUT: the refresh story is "reopen the view"; there is no pull-to-refresh
		// and no preloader-driven background paging in snapshot views.
		if(refreshLayout!=null)
			setRefreshEnabled(false);
	}

	@Override
	public void onDestroyView(){
		if(currentRequest!=null){
			currentRequest.cancel();
			currentRequest=null;
		}
		cancelRelationshipRequests();
		fillRunning=false;
		extensionRunning=false;
		dataLoading=false;
		loadingStatus=null;
		loadingProgress=null;
		super.onDestroyView();
	}

	protected void startFill(){
		if(currentRequest!=null){
			currentRequest.cancel();
			currentRequest=null;
		}
		cancelRelationshipRequests();
		data.clear();
		preloadedData.clear();
		displayItems.clear();
		onResetBeforeFill();
		if(adapter!=null)
			adapter.notifyDataSetChanged();
		long now=System.currentTimeMillis();
		cutoff=computeFillCutoff(now);
		fill=CatchUpFill.initialState();
		extended=false;
		pendingRetry=null;
		fillRunning=true;
		loaded=false;
		dataLoading=true;
		updateFillProgress();
		updateScopeAndSummary();
		showProgress();
		fetchPage(null, false);
	}

	protected void fetchPage(String maxID, boolean extension){
		currentRequest=new GetHomeTimeline(maxID, null, PAGE_SIZE, null)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(List<Status> page){
						if(getActivity()==null)
							return;
						currentRequest=null;
						// MAMMUT: the server's own pagination end can only be read from the RAW
						// page size. Server-side filters (keyword, blur) remove items here, so a
						// filtered page shorter than PAGE_SIZE must never be mistaken for
						// "the server has nothing older" — that is the one claim the footer is
						// allowed to make only when the server licenses it. R4 F4: the raw ids
						// are also the fill's pagination cursor, captured BEFORE filtering.
						ArrayList<String> rawIDs=new ArrayList<>(page.size());
						for(Status s:page)
							rawIDs.add(s.id);
						AccountSessionManager.get(accountID).filterStatuses(page, FilterContext.HOME);
						if(extension){
							onExtensionPageLoaded(page, rawIDs);
						}else{
							onFillPageLoaded(page, rawIDs);
						}
					}

					@Override
					public void onError(ErrorResponse error){
						if(getActivity()==null)
							return;
						currentRequest=null;
						if(extension){
							extensionRunning=false;
							// The failed tap leaves all existing content untouched;
							// the inline row offers the retry.
							pendingRetry=HomeSnapshotFillFragment.this::loadOlderPosts;
							updateTrailingRow();
						}else if(data.isEmpty()){
							// First request failed: no snapshot exists and none is faked.
							// The framework error view's Try again restarts the whole fill.
							fillRunning=false;
							dataLoading=false;
							HomeSnapshotFillFragment.this.onError(error);
						}else{
							// Error mid-fill: keep what loaded, offer to resume from
							// the last cursor.
							fillRunning=false;
							dataLoading=false;
							loaded=true;
							dataLoaded();
							pendingRetry=HomeSnapshotFillFragment.this::retryMidFill;
							buildList();
						}
					}
				})
				.exec(accountID);
	}

	protected void onFillPageLoaded(List<Status> page, List<String> rawIDs){
		ArrayList<CatchUpFill.PageItem> items=new ArrayList<>(page.size());
		for(Status s:page)
			items.add(new CatchUpFill.PageItem(s.id, s.createdAt.toEpochMilli()));
		int maxPosts=getMaxPosts();
		// Inclusion tests the wrapper's createdAt — a boost of a week-old post inside
		// the window counts. Pages are newest-first, so every wrapper from the first
		// older-than-cutoff one on is dropped as a boundary straggler.
		int keep=CatchUpFill.onFillPage(fill, rawIDs, items, cutoff, PAGE_SIZE, maxPosts, getRequestCeiling());
		if(keep<page.size())
			page=new ArrayList<>(page.subList(0, keep));
		if(!page.isEmpty())
			ingest(page);
		if(fill.end==CatchUpFill.End.NONE){
			updateFillProgress();
			onFillPageProgress();
			// R4 F4: the fill cursor is the RAW oldest of the last page, so a page
			// that filtering emptied still advances — the same page can never repeat.
			fetchPage(fill.networkCursor, false);
		}else{
			if(fill.end==CatchUpFill.End.CAP){
				// Trim to the cap; the trimmed stragglers stay re-reachable because the
				// first extension fetch keys on the oldest *kept* wrapper.
				while(data.size()>maxPosts)
					data.remove(data.size()-1);
				if(!data.isEmpty())
					CatchUpFill.noteCapTrim(fill, data.get(data.size()-1).id);
			}
			endFill();
		}
	}

	protected void ingest(List<Status> page){
		for(Status s:page){
			data.add(s);
			addAccountToKnown(s);
		}
		postprocessNewlyLoadedStatuses(page);
	}

	protected void loadRelationshipsForStatuses(Collection<Status> statuses){
		Set<String> ids=collectAccountIDs(statuses);
		if(!ids.isEmpty())
			loadRelationships(ids);
	}

	static Set<String> collectAccountIDs(Collection<Status> statuses){
		if(statuses==null || statuses.isEmpty())
			return Collections.emptySet();
		LinkedHashSet<String> ids=new LinkedHashSet<>();
		for(Status s:statuses){
			if(s==null)
				continue;
			String id=s.getAccountID();
			if(id!=null)
				ids.add(id);
		}
		return ids;
	}

	protected void endFill(){
		onFillCompleted();
		fillRunning=false;
		dataLoading=false;
		loaded=true;
		currentRequest=null;
		CatchUpFill.prepareExtension(fill);
		dataLoaded();
		updateScopeAndSummary();
		buildList();
	}

	protected void retryMidFill(){
		if(fillRunning)
			return;
		fillRunning=true;
		pendingRetry=null;
		updateTrailingRow();
		fetchPage(fill.networkCursor, false);
	}

	protected void loadOlderPosts(){
		if(extensionRunning || fill.serverEnded)
			return;
		extensionRunning=true;
		pendingRetry=null;
		updateTrailingRow(); // swaps the footer for the inline progress row
		fetchPage(fill.extensionCursor, true);
	}

	protected void onExtensionPageLoaded(List<Status> page, List<String> rawIDs){
		extensionRunning=false;
		extended=true; // the window and the cap no longer gate this view
		ArrayList<CatchUpFill.PageItem> items=new ArrayList<>(page.size());
		for(Status s:page)
			items.add(new CatchUpFill.PageItem(s.id, s.createdAt.toEpochMilli()));
		CatchUpFill.onExtensionPage(fill, rawIDs, items);
		if(!page.isEmpty())
			ingest(page);
		updateScopeAndSummary();
		buildList();
	}

	protected void updateFillProgress(){
		if(getActivity()==null)
			return;
		CatchUpFill.FillProgress progress=CatchUpFill.progress(fill, getRequestCeiling());
		if(loadingProgress!=null){
			loadingProgress.setMax(progress.maxPages);
			if(progress.determinate){
				loadingProgress.setIndeterminate(false);
				loadingProgress.setProgress(progress.pagesFetched);
				loadingProgress.setVisibility(View.VISIBLE);
			}else{
				loadingProgress.setProgress(0);
				loadingProgress.setVisibility(View.GONE);
			}
		}
		if(loadingStatus!=null){
			if(progress.determinate){
				loadingStatus.setText(getResources().getQuantityString(
						getFetchingProgressPluralsRes(),
						progress.postsScanned,
						progress.postsScanned,
						progress.pagesFetched,
						progress.maxPages));
			}else{
				loadingStatus.setText(getFetchingStringRes());
			}
		}
	}

	protected String errorLine(){
		String host=getSession().getInstanceUri().getHost();
		return getString(R.string.catch_up_error_offline, host);
	}

	protected String errorText(){
		return errorLine()+"\n"+getString(getErrorHintRes());
	}

	@Override
	public void onError(ErrorResponse error){
		super.onError(error);
		// Snapshot views never surface raw HTTP codes or server exception text.
		// The 401 reauth path keeps the framework's own copy.
		if(errorView!=null && !doReauthOnErrorRetry){
			TextView text=errorView.findViewById(R.id.error_text);
			if(text!=null)
				text.setText(errorText());
		}
	}

	@Override
	protected void onEmptyViewBtnClick(){
		if(emptyPrimaryAction!=null)
			emptyPrimaryAction.run();
	}

	@Override
	protected void doLoadData(int offset, int count){
		// Reached from the framework's error-retry path (and any other loadData
		// caller): the fill is the only load snapshot views know.
		startFill();
	}

	@Override
	protected FilterContext getFilterContext(){
		return FilterContext.HOME;
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return base.path("/").build();
	}

	/** Hook for subclasses to reset view-specific state or sync preferences before a fill starts. */
	protected void onResetBeforeFill(){}

	/** Computes the epoch-millis cutoff for the snapshot window starting at {@code now}. */
	protected abstract long computeFillCutoff(long now);

	/** Maximum number of statuses to keep before cap truncation. */
	protected abstract int getMaxPosts();

	/** Maximum number of fill page requests before cap truncation. */
	protected abstract int getRequestCeiling();

	/** Hook invoked after an intermediate fill page completes and paging continues. */
	protected void onFillPageProgress(){}

	/** Hook invoked when a fill finishes, before extension preparation and list rebuild. */
	protected void onFillCompleted(){}

	/** Rebuilds display items and empty view state from the current {@code data}. */
	protected abstract void buildList();

	/**
	 * Updates only the trailing footer, progress, or retry row. Defaults to {@link #buildList()}
	 * so subclasses without targeted row updates keep full rebuild behavior.
	 */
	protected void updateTrailingRow(){
		buildList();
	}

	/** Updates header scope and summary text views. */
	protected abstract void updateScopeAndSummary();

	@StringRes
	protected abstract int getFetchingStringRes();

	@PluralsRes
	protected abstract int getFetchingProgressPluralsRes();

	@StringRes
	protected abstract int getErrorHintRes();
}
