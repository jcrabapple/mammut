package org.joinmastodon.android.fragments.discover;

import android.net.Uri;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.DiscoverInfoBannerHelper;

public class FederatedTimelineFragment extends BasePublicTimelineFragment{
	@Override
	protected int getTitleRes(){
		return R.string.nav_destination_federated;
	}

	@Override
	protected int getSubtitleRes(){
		return R.string.nav_subtitle_federated;
	}

	@Override
	protected DiscoverInfoBannerHelper.BannerType getBannerType(){
		return DiscoverInfoBannerHelper.BannerType.FEDERATED_TIMELINE;
	}

	@Override
	protected boolean isLocal(){
		return false;
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return base.path(isInstanceAkkoma() ? "/main/all" : "/public").build();
	}
}
