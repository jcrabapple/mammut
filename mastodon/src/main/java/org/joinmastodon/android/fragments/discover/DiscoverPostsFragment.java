package org.joinmastodon.android.fragments.discover;

import android.net.Uri;
import android.util.Log;

import org.joinmastodon.android.api.requests.trends.GetTrendingStatuses;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.utils.DiscoverInfoBannerHelper;

import java.util.List;

import me.grishka.appkit.api.SimpleCallback;

public class DiscoverPostsFragment extends BaseDiscoverTimelineFragment{
	private static final String TAG="DiscoverPostsFragment";
	private int realOffset=0;

	@Override
	protected DiscoverInfoBannerHelper.BannerType getBannerType(){
		return DiscoverInfoBannerHelper.BannerType.TRENDING_POSTS;
	}

	@Override
	protected void doLoadData(int offset, int count){
		// MAMMUT: this screen had no diagnostics at all, which made "it spins forever" impossible
		// to tell apart from "the request never left the device" or "every item was dropped".
		Log.i(TAG, "doLoadData: offset="+offset+" count="+count+" account="+accountID);
		currentRequest=new GetTrendingStatuses(offset==0 ? 0 : realOffset, count)
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(List<Status> result){
						boolean hasMore=!result.isEmpty();
						realOffset+=result.size();
						AccountSessionManager.get(accountID).filterStatuses(result, getFilterContext());
						Log.i(TAG, "trending statuses: "+result.size()+" items after filtering");
						onDataLoaded(result, hasMore);
						bannerHelper.onBannerBecameVisible();
					}

					@Override
					public void onError(me.grishka.appkit.api.ErrorResponse error){
						Log.e(TAG, "trending statuses failed: "+error);
						super.onError(error);
					}
				}).exec(accountID);
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return isInstanceAkkoma() ? null : base.path("/explore/posts").build();
	}
}
