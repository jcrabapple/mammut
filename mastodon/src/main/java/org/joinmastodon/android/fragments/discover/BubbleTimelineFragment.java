package org.joinmastodon.android.fragments.discover;

import android.net.Uri;

import org.joinmastodon.android.api.requests.timelines.GetBubbleTimeline;
import org.joinmastodon.android.ui.utils.DiscoverInfoBannerHelper;

public class BubbleTimelineFragment extends BaseDiscoverTimelineFragment{
	@Override
	protected DiscoverInfoBannerHelper.BannerType getBannerType(){
		return DiscoverInfoBannerHelper.BannerType.BUBBLE_TIMELINE;
	}

	@Override
	protected boolean wantsComposeButton(){
		return true;
	}

	@Override
	protected void doLoadData(int offset, int count){
		currentRequest=new GetBubbleTimeline(getMaxID(), count, getLocalPrefs().timelineReplyVisibility)
				.setCallback(createMaxIDCallback())
				.exec(accountID);
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return isInstanceAkkoma() ? base.path("/main/bubble").build() : null;
	}
}
