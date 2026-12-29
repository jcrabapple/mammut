package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.lists.GetList;
import org.joinmastodon.android.api.requests.timelines.GetListTimeline;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.ListDeletedEvent;
import org.joinmastodon.android.events.ListUpdatedEvent;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FollowList;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.TimelineDefinition;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.parceler.Parcels;

import java.util.List;
import java.util.Objects;

import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.V;

public class ListTimelineCustomFragment extends PinnableStatusListFragment {
	private String listID;
	private String listTitle;
	@Nullable
	private FollowList.RepliesPolicy repliesPolicy;
	private boolean exclusive;
	private boolean initialListLoaded;
	private APIRequest<?> getListRequest;

	@Override
	protected boolean wantsComposeButton() {
		return true;
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		E.register(this);
	}

	@Override
	public void onDestroy() {
		E.unregister(this);
		if (getListRequest != null) {
			getListRequest.cancel();
			getListRequest = null;
		}
		super.onDestroy();
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		if (listID == null) {
			Bundle args = getArguments();
			FollowList parcelableList = args != null
					? Parcels.unwrap(BundleIntentCompat.getParcelable(args, "list", Parcelable.class))
					: null;
			ListMetadata initial = parcelableList != null
					? ListMetadata.fromFollowList(parcelableList)
					: ListMetadata.fromDiscreteArgs(
							args != null ? args.getString("listID") : null,
							args != null ? args.getString("listTitle") : null,
							args != null && args.getBoolean("listIsExclusive"),
							args != null ? args.getInt("repliesPolicy", FollowList.RepliesPolicy.LIST.ordinal()) : FollowList.RepliesPolicy.LIST.ordinal()
					);
			listID = initial.id;
			listTitle = initial.title;
			exclusive = initial.exclusive;
			repliesPolicy = initial.repliesPolicy;
		}

		setTitle(listTitle);
		setHasOptionsMenu(true);

		if (!initialListLoaded && listID != null && accountID != null) {
			initialListLoaded = true;
			if (getListRequest != null)
				getListRequest.cancel();
			getListRequest = new GetList(listID).setCallback(new Callback<>() {
				@Override
				public void onSuccess(FollowList followList) {
					getListRequest = null;
					if (getActivity() == null || followList == null) return;
					applyFollowList(followList);
					AccountSessionManager.get(accountID).getCacheController().updateList(followList);
				}

				@Override
				public void onError(ErrorResponse error) {
					getListRequest = null;
					Activity a = getActivity();
					if (a == null) return;
					error.showToast(a);
				}
			}).exec(accountID);
		}
	}

	private void applyFollowList(FollowList followList) {
		ListMetadata updated = ListMetadata.fromFollowList(followList);
		listTitle = updated.title;
		repliesPolicy = updated.repliesPolicy;
		exclusive = updated.exclusive;
		setTitle(listTitle);
	}

	private FollowList buildFollowList() {
		FollowList list = new FollowList();
		list.id = listID;
		list.title = listTitle != null ? listTitle : "";
		list.repliesPolicy = repliesPolicy != null ? repliesPolicy : FollowList.RepliesPolicy.LIST;
		list.exclusive = exclusive;
		return list;
	}

	private boolean isEmbeddedTab() {
		Bundle args = getArguments();
		return ListEventPolicy.isEmbeddedTab(args != null && args.getBoolean("__is_tab", false), getParentFragment() != null);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
		inflater.inflate(R.menu.list, menu);
		super.onCreateOptionsMenu(menu, inflater);
		UiUtils.enableOptionsMenuIcons(getContext(), menu, R.id.pin);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		if (super.onOptionsItemSelected(item)) return true;
		int id = item.getItemId();
		if (id == R.id.members) {
			if (getActivity() == null || listID == null) return true;
			Bundle args = new Bundle();
			args.putString("account", accountID);
			args.putParcelable("list", Parcels.wrap(buildFollowList()));
			Nav.go(getActivity(), ListMembersFragment.class, args);
			return true;
		} else if (id == R.id.edit) {
			if (getActivity() == null || listID == null) return true;
			Bundle args = new Bundle();
			args.putString("account", accountID);
			args.putParcelable("list", Parcels.wrap(buildFollowList()));
			Nav.go(getActivity(), EditListFragment.class, args);
			return true;
		} else if (id == R.id.delete) {
			if (getActivity() == null || listID == null) return true;
			UiUtils.confirmDeleteList(getActivity(), accountID, listID, listTitle, () -> {
				AccountSessionManager.get(accountID).getCacheController().deleteList(listID);
				E.post(new ListDeletedEvent(accountID, listID));
			});
			return true;
		}
		return false;
	}

	@Subscribe
	public void onListUpdated(ListUpdatedEvent ev) {
		if (!ListEventPolicy.matchesUpdate(accountID, listID, ev))
			return;
		applyFollowList(ev.list);
	}

	@Subscribe
	public void onListDeleted(ListDeletedEvent ev) {
		if (!ListEventPolicy.shouldFinishOnDelete(accountID, listID, ev, isEmbeddedTab()))
			return;
		if (getActivity() != null) {
			Nav.finish(this);
		}
	}

	@Override
	protected TimelineDefinition makeTimelineDefinition() {
		return TimelineDefinition.ofList(listID, listTitle, exclusive);
	}

	@Override
	protected void doLoadData(int offset, int count) {
		currentRequest=new GetListTimeline(listID, getMaxID(), null, count, null, getLocalPrefs().timelineReplyVisibility)
				.setCallback(new SimpleCallback<>(this) {
					@Override
					public void onSuccess(List<Status> result) {
						if(getActivity()==null) return;
						boolean more=applyMaxID(result);
						AccountSessionManager.get(accountID).filterStatuses(result, getFilterContext());
						onDataLoaded(result, more);
					}
				})
				.exec(accountID);
	}

	@Override
	protected void onShown() {
		super.onShown();
		if(!getArguments().getBoolean("noAutoLoad") && !loaded && !dataLoading)
			loadData();
	}

	@Override
	public void onFabClick(View v){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), ComposeFragment.class, args);
	}

	@Override
	protected void onSetFabBottomInset(int inset) {
		((ViewGroup.MarginLayoutParams) fab.getLayoutParams()).bottomMargin=V.dp(24)+inset;
	}

	@Override
	protected FilterContext getFilterContext() {
		return FilterContext.HOME;
	}

	@Override
	public Uri getWebUri(Uri.Builder base) {
		return base.path("/lists/" + listID).build();
	}

	/** Pure-Java representation of list metadata parsed from parcelable or discrete arguments. */
	static final class ListMetadata {
		final String id;
		final String title;
		final boolean exclusive;
		final FollowList.RepliesPolicy repliesPolicy;

		ListMetadata(String id, String title, boolean exclusive, FollowList.RepliesPolicy repliesPolicy) {
			this.id = id;
			this.title = title;
			this.exclusive = exclusive;
			this.repliesPolicy = repliesPolicy != null ? repliesPolicy : FollowList.RepliesPolicy.LIST;
		}

		static ListMetadata fromFollowList(FollowList list) {
			return new ListMetadata(list.id, list.title, list.exclusive, list.repliesPolicy);
		}

		static ListMetadata fromDiscreteArgs(String id, String title, boolean exclusive, int repliesPolicyOrdinal) {
			FollowList.RepliesPolicy[] policies = FollowList.RepliesPolicy.values();
			FollowList.RepliesPolicy policy = (repliesPolicyOrdinal >= 0 && repliesPolicyOrdinal < policies.length)
					? policies[repliesPolicyOrdinal]
					: FollowList.RepliesPolicy.LIST;
			return new ListMetadata(id, title, exclusive, policy);
		}
	}

	/** Pure-Java event matching and embedded-tab finish rules for {@link ListTimelineCustomFragment}. */
	static final class ListEventPolicy {
		private ListEventPolicy() {}

		static boolean isEmbeddedTab(boolean isTabArg, boolean hasParentFragment) {
			return isTabArg || hasParentFragment;
		}

		static boolean matchesUpdate(String accountID, String listID, ListUpdatedEvent ev) {
			return ev != null
					&& accountID != null && accountID.equals(ev.accountID)
					&& ev.list != null && Objects.equals(listID, ev.list.id);
		}

		static boolean shouldFinishOnDelete(String accountID, String listID, ListDeletedEvent ev, boolean embeddedTab) {
			return !embeddedTab
					&& ev != null
					&& accountID != null && accountID.equals(ev.accountID)
					&& Objects.equals(listID, ev.listID);
		}
	}
}
