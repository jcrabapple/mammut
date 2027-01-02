package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.accounts.GetAccountStatuses;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.RemoveAccountPostsEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.drawables.EmptyDrawable;
import org.joinmastodon.android.ui.utils.HideableSingleViewRecyclerAdapter;
import org.joinmastodon.android.ui.views.FilterChipView;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.parceler.Parcels;

import java.util.Collections;
import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;
import me.grishka.appkit.utils.V;

public class AccountTimelineFragment extends StatusListFragment{
	private Account user;
	private ProfileFilterInlineState<GetAccountStatuses.Filter> filterState;
	private HorizontalScrollView filtersBar;
	private FilterChipView defaultFilter, withRepliesFilter, mediaFilter;
	private HideableSingleViewRecyclerAdapter inlineLoadingAdapter, inlineEmptyAdapter;

	public AccountTimelineFragment(){
		setListLayoutId(R.layout.recycler_fragment_no_refresh);
	}

	public static AccountTimelineFragment newInstance(String accountID, Account profileAccount, boolean load){
		AccountTimelineFragment f=new AccountTimelineFragment();
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", Parcels.wrap(profileAccount));
		if(!load)
			args.putBoolean("noAutoLoad", true);
		args.putBoolean("__is_tab", true);
		f.setArguments(args);
		return f;
	}

	@Override
	public void onAttach(Activity activity){
		user=Parcels.unwrap(BundleIntentCompat.getParcelable(getArguments(), "profileAccount", Parcelable.class));
		filterState=new ProfileFilterInlineState<>(GetAccountStatuses.Filter.DEFAULT);
		super.onAttach(activity);
	}

	@Override
	protected void doLoadData(int offset, int count){
		currentRequest=new GetAccountStatuses(user.id, offset>0 ? getMaxID() : null, null, count, filterState.getCurrentFilter(), null)
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(List<Status> result){
						if(getActivity()==null)
							return;
						boolean empty=result.isEmpty();
						AccountSessionManager.get(accountID).filterStatuses(result, FilterContext.ACCOUNT);
						onDataLoaded(result, !empty);
					}
				})
				.exec(accountID);
	}

	@Override
	protected void onDataLoaded(List<Status> d, boolean more){
		super.onDataLoaded(d, more);
		filterState.onDataLoaded(displayItems.isEmpty(), d.isEmpty(), more);
		syncInlineStateAdapters();
	}

	@Override
	public void onError(ErrorResponse error){
		filterState.onError();
		syncInlineStateAdapters();
		super.onError(error);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		view.setBackground(null); // prevents unnecessary overdraw
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(!getArguments().getBoolean("noAutoLoad") && !loaded && !dataLoading)
			loadData();
	}

	protected void onStatusCreated(Status status){
		if(!AccountSessionManager.getInstance().isSelf(accountID, user) || !AccountSessionManager.getInstance().isSelf(accountID, status.account))
			return;
		GetAccountStatuses.Filter filter=filterState.getCurrentFilter();
		if(filter==GetAccountStatuses.Filter.DEFAULT){
			// Keep replies to self, discard all other replies
			if(status.inReplyToAccountId!=null && !status.inReplyToAccountId.equals(AccountSessionManager.getInstance().getAccount(accountID).self.id))
				return;
		}else if(filter==GetAccountStatuses.Filter.MEDIA){
			if(status.mediaAttachments.isEmpty())
				return;
		}
		prependItems(Collections.singletonList(status), true);
		filterState.onItemsPrepended(displayItems.isEmpty());
		syncInlineStateAdapters();
	}

	@Override
	protected void onRemoveAccountPostsEvent(RemoveAccountPostsEvent ev){
		// no-op
	}

	@Override
	protected RecyclerView.Adapter getAdapter(){
		filtersBar=new HorizontalScrollView(getActivity());
		LinearLayout filtersLayout=new LinearLayout(getActivity());
		filtersBar.addView(filtersLayout);
		filtersLayout.setOrientation(LinearLayout.HORIZONTAL);
		filtersLayout.setPadding(V.dp(16), V.dp(16), V.dp(16), V.dp(8));
		filtersLayout.setDividerDrawable(new EmptyDrawable(V.dp(8), 1));
		filtersLayout.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);

		GetAccountStatuses.Filter filter=filterState.getCurrentFilter();
		defaultFilter=new FilterChipView(getActivity());
		defaultFilter.setText(R.string.posts);
		defaultFilter.setTag(GetAccountStatuses.Filter.DEFAULT);
		defaultFilter.setSelected(filter==GetAccountStatuses.Filter.DEFAULT);
		defaultFilter.setOnClickListener(this::onFilterClick);
		filtersLayout.addView(defaultFilter);

		withRepliesFilter=new FilterChipView(getActivity());
		withRepliesFilter.setText(R.string.posts_and_replies);
		withRepliesFilter.setTag(GetAccountStatuses.Filter.INCLUDE_REPLIES);
		withRepliesFilter.setSelected(filter==GetAccountStatuses.Filter.INCLUDE_REPLIES);
		withRepliesFilter.setOnClickListener(this::onFilterClick);
		filtersLayout.addView(withRepliesFilter);

		mediaFilter=new FilterChipView(getActivity());
		mediaFilter.setText(R.string.media);
		mediaFilter.setTag(GetAccountStatuses.Filter.MEDIA);
		mediaFilter.setSelected(filter==GetAccountStatuses.Filter.MEDIA);
		mediaFilter.setOnClickListener(this::onFilterClick);
		filtersLayout.addView(mediaFilter);

		inlineLoadingAdapter=ProfileFilterInlineState.createInlineLoadingAdapter(getActivity());
		inlineEmptyAdapter=ProfileFilterInlineState.createInlineEmptyAdapter(getActivity());
		syncInlineStateAdapters();

		MergeRecyclerAdapter mergeAdapter=new MergeRecyclerAdapter();
		mergeAdapter.addAdapter(new SingleViewRecyclerAdapter(filtersBar));
		mergeAdapter.addAdapter(super.getAdapter());
		mergeAdapter.addAdapter(inlineLoadingAdapter);
		mergeAdapter.addAdapter(inlineEmptyAdapter);
		return mergeAdapter;
	}

	private void syncInlineStateAdapters(){
		if(inlineLoadingAdapter!=null)
			inlineLoadingAdapter.setVisible(filterState.isLoadingVisible());
		if(inlineEmptyAdapter!=null)
			inlineEmptyAdapter.setVisible(filterState.isEmptyVisible());
	}

	private FilterChipView getViewForFilter(GetAccountStatuses.Filter filter){
		return switch(filter){
			case DEFAULT -> defaultFilter;
			case INCLUDE_REPLIES -> withRepliesFilter;
			case MEDIA -> mediaFilter;
			default -> throw new IllegalStateException("Unexpected value: "+filter);
		};
	}

	private void onFilterClick(View v){
		GetAccountStatuses.Filter prevFilter=filterState.getCurrentFilter();
		GetAccountStatuses.Filter newFilter=(GetAccountStatuses.Filter) v.getTag();
		if(!filterState.selectFilter(newFilter))
			return;
		// TODO maybe cache the filtered timelines that were already loaded?
		if(currentRequest!=null){
			currentRequest.cancel();
			currentRequest=null;
		}
		getViewForFilter(prevFilter).setSelected(false);
		v.setSelected(true);
		preloadedData.clear();
		int size=displayItems.size();
		onClearItems();
		if(size>0)
			adapter.notifyItemRangeRemoved(0, size);
		loaded=false;
		dataLoading=true;
		syncInlineStateAdapters();
		doLoadData();
	}

	// MOSHIDON:
	@Override
	protected FilterContext getFilterContext() {
		return FilterContext.ACCOUNT;
	}

	@Override
	public Uri getWebUri(Uri.Builder base) {
		// could return different uris based on filter (e.g. media -> "/media"), but i want to
		// return the remote url to the user, and i don't know whether i'd need to append
		// '#media' (akkoma/pleroma) or '/media' (glitch/mastodon) since i don't know anything
		// about the remote instance. so, just returning the base url to the user instead
		return Uri.parse(user.url);
	}
}
