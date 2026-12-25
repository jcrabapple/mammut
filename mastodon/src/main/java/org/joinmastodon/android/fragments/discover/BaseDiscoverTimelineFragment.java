package org.joinmastodon.android.fragments.discover;

import android.os.Bundle;

import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.fragments.StatusListFragment;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.utils.DiscoverInfoBannerHelper;

import java.util.List;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.MergeRecyclerAdapter;

public abstract class BaseDiscoverTimelineFragment extends StatusListFragment{
	protected DiscoverInfoBannerHelper bannerHelper;

	protected abstract DiscoverInfoBannerHelper.BannerType getBannerType();

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		bannerHelper=new DiscoverInfoBannerHelper(getBannerType(), accountID);
	}

	protected SimpleCallback<List<Status>> createMaxIDCallback(){
		return new SimpleCallback<>(this){
			@Override
			public void onSuccess(List<Status> result){
				if(getActivity()==null) return;
				boolean more=applyMaxID(result);
				AccountSessionManager.get(accountID).filterStatuses(result, getFilterContext());
				onDataLoaded(result, more);
				bannerHelper.onBannerBecameVisible();
			}
		};
	}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		MergeRecyclerAdapter adapter=new MergeRecyclerAdapter();
		bannerHelper.maybeAddBanner(list, adapter);
		adapter.addAdapter(super.getAdapter());
		return adapter;
	}

	@Override
	protected FilterContext getFilterContext(){
		return FilterContext.PUBLIC;
	}
}
