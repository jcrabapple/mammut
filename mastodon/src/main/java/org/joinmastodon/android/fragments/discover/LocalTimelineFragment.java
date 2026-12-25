package org.joinmastodon.android.fragments.discover;

import android.net.Uri;

import org.joinmastodon.android.R;
import org.joinmastodon.android.ui.utils.DiscoverInfoBannerHelper;

public class LocalTimelineFragment extends BasePublicTimelineFragment{
	@Override
	protected int getTitleRes(){
		return R.string.nav_destination_local;
	}

	@Override
	protected int getSubtitleRes(){
		return R.string.nav_subtitle_local;
	}

	@Override
	protected DiscoverInfoBannerHelper.BannerType getBannerType(){
		return DiscoverInfoBannerHelper.BannerType.LOCAL_TIMELINE;
	}

	@Override
	protected boolean isLocal(){
		return true;
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return base.path(isInstanceAkkoma() ? "/main/public" : "/public/local").build();
	}
}
