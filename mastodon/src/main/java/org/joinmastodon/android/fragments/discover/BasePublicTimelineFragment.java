package org.joinmastodon.android.fragments.discover;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.timelines.GetPublicTimeline;
import org.joinmastodon.android.fragments.HomeFragment;
import org.joinmastodon.android.ui.utils.NavToolbarUtils;
import org.joinmastodon.android.utils.ProvidesAssistContent;

import androidx.annotation.StringRes;

public abstract class BasePublicTimelineFragment extends BaseDiscoverTimelineFragment implements ProvidesAssistContent.ProvidesWebUri{
	@StringRes
	protected abstract int getTitleRes();

	@StringRes
	protected abstract int getSubtitleRes();

	protected abstract boolean isLocal();

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		// MAMMUT: title + supporting line, only when this fragment is a root
		// destination; inside a home pager tab the bar belongs to HomeTabFragment
		if(getParentFragment() instanceof HomeFragment){
			setTitle(getTitleRes());
			setSubtitle(getSubtitleRes());
			setHasOptionsMenu(true);
		}
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		// MAMMUT: root destinations carry the avatar/account-switcher entry point
		if(getParentFragment() instanceof HomeFragment){
			NavToolbarUtils.addAvatarButton(getActivity(), getToolbar(), getParentFragment(), accountID);
			NavToolbarUtils.addUnreadChip(getActivity(), getToolbar(), getParentFragment(), accountID);
		}
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		// MAMMUT: search entry point, root destinations only
		if(getParentFragment() instanceof HomeFragment)
			inflater.inflate(R.menu.nav_toolbar, menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(item.getItemId()==R.id.nav_search){
			NavToolbarUtils.openDiscover(getActivity(), accountID);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	protected void doLoadData(int offset, int count){
		currentRequest=new GetPublicTimeline(isLocal(), false, getMaxID(), null, count, null, getLocalPrefs().timelineReplyVisibility)
				.setCallback(createMaxIDCallback())
				.exec(accountID);
	}
}
