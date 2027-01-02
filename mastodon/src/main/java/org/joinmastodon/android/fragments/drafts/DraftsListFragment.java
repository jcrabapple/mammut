package org.joinmastodon.android.fragments.drafts;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentTransaction;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIController;
import org.joinmastodon.android.api.requests.statuses.DeleteScheduledStatus;
import org.joinmastodon.android.api.requests.statuses.GetScheduledStatuses;
import org.joinmastodon.android.api.requests.statuses.UpdateScheduledStatus;
import org.joinmastodon.android.drafts.ComposeDraft;
import org.joinmastodon.android.drafts.DraftAttachment;
import org.joinmastodon.android.drafts.DraftStore;
import org.joinmastodon.android.drafts.Segment;
import org.joinmastodon.android.events.ScheduledStatusCreatedEvent;
import org.joinmastodon.android.events.ScheduledStatusUpdatedEvent;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.fragments.MastodonToolbarFragment;
import org.joinmastodon.android.model.Attachment;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.ScheduledStatus;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.Snackbar;
import org.joinmastodon.android.ui.tabs.TabLayout;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.parceler.Parcels;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.squareup.otto.Subscribe;

import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.V;
import me.grishka.appkit.views.RecursiveSwipeRefreshLayout;
import me.grishka.appkit.views.UsableRecyclerView;

/**
 * MAMMUT: Composer 2.0 (§3) — the drafts screen. Two tabs: Drafts, filled by
 * the shared {@link DraftStore}, and Scheduled, an empty placeholder until
 * slice 3. Both the screen and the composer use the one store — there is no
 * second drafts implementation inside the composer (§6).
 */
public class DraftsListFragment extends MastodonToolbarFragment{
	private String accountID;
	private TabLayout tabLayout;
	private DraftsPageFragment draftsPage;
	private ScheduledPageFragment scheduledPage;
	private Fragment visiblePage;

	public DraftsListFragment(){
		// MAMMUT: not R.layout.fragment_drafts. Appkit's ToolbarFragment inflates the layout
		// given to super() and adds onCreateContentView()'s view into that layout's
		// R.id.appkit_content, so this must be a toolbar frame. Passing the content layout
		// here made the appkit_content lookup return null and crashed on addView.
		super();
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setRetainInstance(true);
		accountID=getArguments().getString("account");
		setTitle(R.string.drafts);
	}

	@Override
	public View onCreateContentView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
		View view=inflater.inflate(R.layout.fragment_drafts, container, false);
		tabLayout=view.findViewById(R.id.tabbar);
		tabLayout.setTabTextColors(UiUtils.getThemeColor(getActivity(), R.attr.colorM3OnSurfaceVariant), UiUtils.getThemeColor(getActivity(), R.attr.colorM3Primary));
		tabLayout.setTabTextSize(V.dp(14));
		tabLayout.addTab(tabLayout.newTab().setText(R.string.drafts));
		tabLayout.addTab(tabLayout.newTab().setText(R.string.scheduled));
		tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener(){
			@Override
			public void onTabSelected(TabLayout.Tab tab){
				showPage(tab.getPosition());
			}

			@Override
			public void onTabUnselected(TabLayout.Tab tab){}

			@Override
			public void onTabReselected(TabLayout.Tab tab){}
		});
		if(savedInstanceState==null){
			// Review M2: the requested tab decides which page starts
			// visible — the snackbar's View action lands here with
			// tab=1, and selecting it before visiblePage matches the
			// actually-shown page used to throw hide(null) and then
			// desync the tabs when visiblePage was overwritten below.
			int initialTab=getArguments()!=null ? getArguments().getInt("tab", 0) : 0;
			createPages(initialTab);
			// MAMMUT: Composer 2.0 (§5) — the composer's "Scheduled for … ·
			// View" snackbar lands here directly on the Scheduled tab.
			if(initialTab==1 && tabLayout.getTabCount()>1)
				tabLayout.getTabAt(1).select();
		}else{
			draftsPage=(DraftsPageFragment) getChildFragmentManager().findFragmentByTag("drafts");
			scheduledPage=(ScheduledPageFragment) getChildFragmentManager().findFragmentByTag("scheduled");
			if(draftsPage==null || scheduledPage==null){
				// The child fragments died without saved tags (retained parent)
				// — rebuild the pages instead of rendering empty tabs (N1).
				createPages(0);
			}else if(visiblePage==null){
				// Process-death recreation: the child manager restored each
				// page's hidden state, so visiblePage can be rebuilt from it.
				visiblePage=draftsPage.isHidden() ? scheduledPage : draftsPage;
			}
			// Wave 3 Q-H14: keep TabLayout selection in sync with restored visiblePage
			int restoredTab=visiblePage==scheduledPage ? 1 : 0;
			if(restoredTab<tabLayout.getTabCount() && tabLayout.getSelectedTabPosition()!=restoredTab)
				tabLayout.getTabAt(restoredTab).select();
		}
		return view;
	}

	private void createPages(int initialTab){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		draftsPage=new DraftsPageFragment();
		draftsPage.setArguments(args);
		scheduledPage=new ScheduledPageFragment();
		scheduledPage.setArguments(args);
		// Review M2: hide the page the user did NOT ask for up front, so
		// visiblePage always matches what is actually on screen before any
		// tab-selection listener can run.
		visiblePage=initialTab==1 ? scheduledPage : draftsPage;
		getChildFragmentManager().beginTransaction()
				.add(R.id.drafts_page_container, draftsPage, "drafts")
				.add(R.id.drafts_page_container, scheduledPage, "scheduled")
				.hide(initialTab==1 ? draftsPage : scheduledPage)
				.commit();
	}

	private void showPage(int position){
		Fragment target=position==0 ? draftsPage : scheduledPage;
		if(target==null || target==visiblePage)
			return;
		FragmentTransaction transaction=getChildFragmentManager().beginTransaction();
		if(visiblePage!=null)
			transaction.hide(visiblePage);
		transaction.show(target).commit();
		visiblePage=target;
		// Audit R1 F10: hide/show does NOT change a fragment's lifecycle —
		// the Scheduled page stays RESUMED while hidden, so its onResume
		// reload never fires on a tab switch. Refresh it as it appears, or
		// a schedule created (or cancelled) while the Drafts tab was up
		// would stay stale until the whole screen left and returned.
		if(target==scheduledPage && ScheduledRefresh.shouldReloadOnShow(scheduledPage.isLoaded()))
			scheduledPage.reload();
	}

	/**
	 * Audit R1 F10 — the pure refresh policy for the hidden Scheduled tab:
	 * showing the page reloads it once it has loaded before (a first show
	 * loads in onCreateView), and a create event landing while the page is
	 * hidden forces a reload so the tab is fresh when shown.
	 */
	public static class ScheduledRefresh{
		public static boolean shouldReloadOnShow(boolean pageLoaded){
			return pageLoaded;
		}

		public static boolean shouldReloadOnCreateEvent(boolean pageHidden, boolean pageLoaded){
			return pageHidden && pageLoaded;
		}
	}

	/**
	 * Pure-Java list updater for {@link ScheduledPageFragment}: applies an
	 * in-place reschedule or content replacement and keeps the list sorted
	 * soonest scheduled time first.
	 */
	public static final class ScheduledListUpdater{
		private ScheduledListUpdater(){}

		public static void applyUpdate(List<ScheduledStatus> list, String oldId, ScheduledStatus updated){
			if(list==null || updated==null)
				return;
			list.removeIf(s->s!=null && ((oldId!=null && oldId.equals(s.id)) || (updated.id!=null && updated.id.equals(s.id))));
			list.add(updated);
			list.sort(Comparator.comparing(s->s.scheduledAt, Comparator.nullsLast(Comparator.naturalOrder())));
		}
	}

	/**
	 * Pure-Java state machine for {@link ScheduledPageFragment}: tracks mutually
	 * exclusive page-level UI states ({@link UiState}) and pagination footer
	 * states ({@link PaginationState}) so initial loads, refresh errors, and
	 * pagination errors are handled deterministically and unit-tested on the JVM.
	 */
	public static final class ScheduledStateMachine{
		public enum UiState{
			INITIAL_LOADING,
			CONTENT,
			EMPTY,
			INITIAL_ERROR
		}

		public enum PaginationState{
			IDLE,
			LOADING_MORE,
			ERROR
		}

		private UiState uiState=UiState.INITIAL_LOADING;
		private PaginationState paginationState=PaginationState.IDLE;
		private boolean loaded;
		private boolean refreshing;
		private String nextMaxID;

		public UiState getUiState(){
			return uiState;
		}

		public PaginationState getPaginationState(){
			return paginationState;
		}

		public boolean isLoaded(){
			return loaded;
		}

		public boolean isRefreshing(){
			return refreshing;
		}

		public String getNextMaxID(){
			return nextMaxID;
		}

		public boolean hasFooter(){
			return uiState==UiState.CONTENT && (paginationState==PaginationState.LOADING_MORE || paginationState==PaginationState.ERROR);
		}

		public void onStartPageOne(boolean hasExistingItems){
			refreshing=true;
			paginationState=PaginationState.IDLE;
			if(!hasExistingItems)
				uiState=UiState.INITIAL_LOADING;
		}

		public void onPageOneSuccess(boolean resultEmpty, String newNextMaxID){
			loaded=true;
			refreshing=false;
			nextMaxID=newNextMaxID;
			paginationState=PaginationState.IDLE;
			uiState=resultEmpty ? UiState.EMPTY : UiState.CONTENT;
		}

		public void onPageOneError(boolean hasExistingItems){
			refreshing=false;
			paginationState=PaginationState.IDLE;
			uiState=hasExistingItems ? UiState.CONTENT : UiState.INITIAL_ERROR;
		}

		public boolean canAutoLoadMore(int lastVisiblePosition, int itemCount){
			return uiState==UiState.CONTENT
					&& !refreshing
					&& paginationState==PaginationState.IDLE
					&& nextMaxID!=null
					&& itemCount>0
					&& lastVisiblePosition>=itemCount-1;
		}

		public boolean canStartLoadMore(){
			return uiState==UiState.CONTENT
					&& !refreshing
					&& paginationState!=PaginationState.LOADING_MORE
					&& nextMaxID!=null;
		}

		public void onStartLoadMore(){
			paginationState=PaginationState.LOADING_MORE;
		}

		public void onLoadMoreSuccess(String newNextMaxID){
			onLoadMoreSuccess(false, newNextMaxID);
		}

		public void onLoadMoreSuccess(boolean isEmpty, String newNextMaxID){
			paginationState=PaginationState.IDLE;
			if(isEmpty){
				uiState=UiState.EMPTY;
				nextMaxID=null;
				return;
			}
			nextMaxID=newNextMaxID;
			uiState=UiState.CONTENT;
		}

		public void onLoadMoreError(){
			if(uiState!=UiState.CONTENT)
				return;
			paginationState=PaginationState.ERROR;
		}

		public void onItemRemoved(boolean isNowEmpty){
			if(isNowEmpty){
				uiState=UiState.EMPTY;
				paginationState=PaginationState.IDLE;
				nextMaxID=null;
			}
		}
	}

	/**
	 * MAMMUT: Composer 2.0 (§3) — the Drafts tab: rows with a text preview, a
	 * factual subtitle, overflow Delete, tap to resume in the composer.
	 */
	public static class DraftsPageFragment extends Fragment{
		private static final int TITLE_MAX_CHARS=120;

		private String accountID;
		private final ArrayList<ComposeDraft> drafts=new ArrayList<>();
		private DraftAdapter adapter;
		private UsableRecyclerView list;
		private View emptyView;
		private boolean loaded;

		@Override
		public void onCreate(Bundle savedInstanceState){
			super.onCreate(savedInstanceState);
			accountID=getArguments().getString("account");
		}

		@Override
		public void onResume(){
			super.onResume();
			// MAMMUT: Composer 2.0 (N1) — returning from the composer (or from
			// a delete elsewhere) must not show stale rows: a deleted draft's
			// row would still be listed and tappable. First creation loads in
			// onCreateView instead, so this only fires on later visits.
			if(loaded && list!=null)
				loadDrafts();
		}

		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
			View view=inflater.inflate(R.layout.fragment_drafts_page, container, false);
			list=view.findViewById(R.id.list);
			emptyView=view.findViewById(R.id.empty);
			list.setLayoutManager(new LinearLayoutManager(getActivity()));
			adapter=new DraftAdapter();
			list.setAdapter(adapter);
			if(savedInstanceState==null || !loaded)
				loadDrafts();
			else
				updateEmpty();
			return view;
		}

		private void loadDrafts(){
			DraftStore store=new DraftStore(MastodonApp.context, accountID);
			DraftStore.runInBackground(()->{
				List<ComposeDraft> result=store.list();
				UiUtils.runOnUiThread(()->{
					if(getActivity()==null || list==null || adapter==null)
						return;
					drafts.clear();
					drafts.addAll(result);
					loaded=true;
					adapter.notifyDataSetChanged();
					updateEmpty();
				});
			});
		}

		private void updateEmpty(){
			if(emptyView==null || list==null)
				return;
			boolean empty=drafts.isEmpty();
			emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
			list.setVisibility(empty ? View.GONE : View.VISIBLE);
		}

		private void openDraft(int position){
			if(position<0 || position>=drafts.size() || getActivity()==null)
				return;
			ComposeDraft d=drafts.get(position);
			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putString("draftId", d.id);
			Nav.go(getActivity(), ComposeFragment.class, args);
		}

		private void confirmDeleteDraft(ComposeDraft draft){
			if(getActivity()==null)
				return;
			new M3AlertDialogBuilder(getActivity())
					.setTitle(R.string.delete_draft)
					.setMessage(R.string.delete_draft_message)
					.setPositiveButton(R.string.delete, (dlg, which)->deleteDraft(draft))
					.setNegativeButton(R.string.cancel, null)
					.show();
		}

		private void deleteDraft(ComposeDraft d){
			int idx=drafts.indexOf(d);
			if(idx>=0){
				drafts.remove(idx);
				if(adapter!=null)
					adapter.notifyItemRemoved(idx);
				updateEmpty();
			}
			// The store removes the directory with the media copies inside it
			DraftStore.runInBackground(()->new DraftStore(MastodonApp.context, accountID).delete(d.id));
		}

		private String draftTitle(ComposeDraft d){
			String title=null;
			for(Segment seg:d.segments){
				if(!TextUtils.isEmpty(seg.text)){
					title=seg.text;
					break;
				}
			}
			if(title==null)
				return getString(R.string.draft_media_only);
			return title.length()>TITLE_MAX_CHARS ? title.substring(0, TITLE_MAX_CHARS) : title;
		}

		private String draftSubtitle(ComposeDraft d){
			List<String> parts=new ArrayList<>();
			int posts=d.segments.size();
			parts.add(getResources().getQuantityString(R.plurals.draft_x_posts, posts, posts));
			int images=0, media=0;
			for(Segment seg:d.segments){
				for(DraftAttachment att:seg.attachments){
					if(att.mimeType!=null && att.mimeType.startsWith("image/"))
						images++;
					else
						media++;
				}
			}
			if(images>0)
				parts.add(getResources().getQuantityString(R.plurals.draft_x_images, images, images));
			if(media>0)
				parts.add(getResources().getQuantityString(R.plurals.draft_x_media, media, media));
			parts.add(getString(R.string.draft_edited_ago,
					UiUtils.formatRelativeTimestampAsMinutesAgo(getActivity(), Instant.ofEpochMilli(d.updatedAt), true)));
			return TextUtils.join(" · ", parts);
		}

		private class DraftAdapter extends RecyclerView.Adapter<DraftHolder>{
			@NonNull
			@Override
			public DraftHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType){
				return new DraftHolder(getActivity().getLayoutInflater().inflate(R.layout.item_draft, parent, false));
			}

			@Override
			public void onBindViewHolder(@NonNull DraftHolder holder, int position){
				ComposeDraft d=drafts.get(position);
				holder.title.setText(draftTitle(d));
				holder.subtitle.setText(draftSubtitle(d));
				holder.itemView.setOnClickListener(v->openDraft(holder.getAdapterPosition()));
				holder.overflow.setOnClickListener(v->{
					PopupMenu menu=new PopupMenu(getActivity(), holder.overflow);
					menu.inflate(R.menu.draft_row);
					menu.setOnMenuItemClickListener(item->{
						int pos=holder.getAdapterPosition();
						if(pos!=RecyclerView.NO_POSITION && pos<drafts.size())
							confirmDeleteDraft(drafts.get(pos));
						return true;
					});
					menu.show();
				});
			}

			@Override
			public int getItemCount(){
				return drafts.size();
			}
		}

		private static class DraftHolder extends RecyclerView.ViewHolder{
			final TextView title, subtitle;
			final ImageButton overflow;

			DraftHolder(View itemView){
				super(itemView);
				title=itemView.findViewById(R.id.draft_title);
				subtitle=itemView.findViewById(R.id.draft_subtitle);
				overflow=itemView.findViewById(R.id.draft_overflow);
			}
		}
	}

	/**
	 * MAMMUT: Composer 2.0 (§5) — the Scheduled tab: rows from
	 * {@code GET /api/v1/scheduled_statuses}, soonest scheduled time first,
	 * paginated on {@code Link: next}. The server's timezone-free ISO
	 * instant is shown against the device clock ({@code atZone(systemDefault())}
	 * is the device-clock reading, not a conversion); no attempt is made to
	 * convert the account's timezone.
	 */
	public static class ScheduledPageFragment extends Fragment{
		private static final int PAGE_SIZE=20;
		private static final int PREVIEW_MAX_CHARS=120;

		private String accountID;
		private final ArrayList<ScheduledStatus> statuses=new ArrayList<>();
		private final ScheduledStateMachine state=new ScheduledStateMachine();
		private ScheduledAdapter adapter;
		private RecursiveSwipeRefreshLayout refreshLayout;
		private UsableRecyclerView list;
		private ProgressBar progressBar;
		private View emptyView;
		private View errorView;
		private Button errorRetryButton;
		private boolean pullToRefreshActive;
		private APIRequest<?> currentLoadRequest;

		boolean isLoaded(){
			return state.isLoaded();
		}

		@Override
		public void onCreate(Bundle savedInstanceState){
			super.onCreate(savedInstanceState);
			accountID=getArguments().getString("account");
			// R1 F10: a schedule created from the composer while this page
			// sits hidden behind the Drafts tab must not wait for a tab
			// switch to become visible.
			E.register(this);
		}

		@Override
		public void onDestroy(){
			cancelCurrentRequest();
			E.unregister(this);
			super.onDestroy();
		}

		@Subscribe
		public void onScheduledStatusCreated(ScheduledStatusCreatedEvent event){
			if(accountID!=null && accountID.equals(event.accountID) &&
					ScheduledRefresh.shouldReloadOnCreateEvent(isHidden(), state.isLoaded()))
				reload();
		}

		@Subscribe
		public void onScheduledStatusUpdated(ScheduledStatusUpdatedEvent event){
			if(accountID==null || !accountID.equals(event.accountID) || event.scheduledStatus==null)
				return;
			ScheduledListUpdater.applyUpdate(statuses, event.oldId, event.scheduledStatus);
			if(state.getUiState()==ScheduledStateMachine.UiState.EMPTY)
				state.onPageOneSuccess(false, state.getNextMaxID());
			if(adapter!=null)
				notifyAdapterChangedSafe();
			applyState();
		}

		@Override
		public void onResume(){
			super.onResume();
			// Returning from elsewhere must not show stale rows: a
			// cancelled scheduled post (or one that just published) would
			// still be listed. First creation loads in onCreateView.
			if(state.isLoaded() && list!=null)
				reload();
		}

		@Override
		public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState){
			View view=inflater.inflate(R.layout.fragment_scheduled_page, container, false);
			refreshLayout=view.findViewById(R.id.refresh_layout);
			list=view.findViewById(R.id.list);
			progressBar=view.findViewById(R.id.progress);
			emptyView=view.findViewById(R.id.empty);
			errorView=view.findViewById(R.id.error);
			errorRetryButton=view.findViewById(R.id.error_retry);
			errorRetryButton.setOnClickListener(v->reload());

			int colorBackground=UiUtils.getThemeColor(getActivity(), R.attr.colorM3Background);
			int colorPrimary=UiUtils.getThemeColor(getActivity(), R.attr.colorM3Primary);
			refreshLayout.setProgressBackgroundColorSchemeColor(UiUtils.alphaBlendColors(colorBackground, colorPrimary, 0.11f));
			refreshLayout.setColorSchemeColors(colorPrimary);
			refreshLayout.setOnRefreshListener(this::onRefresh);

			list.setLayoutManager(new LinearLayoutManager(getActivity()));
			adapter=new ScheduledAdapter();
			list.setAdapter(adapter);
			list.addOnScrollListener(new RecyclerView.OnScrollListener(){
				@Override
				public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy){
					LinearLayoutManager lm=(LinearLayoutManager) recyclerView.getLayoutManager();
					if(lm!=null && state.canAutoLoadMore(lm.findLastVisibleItemPosition(), statuses.size()))
						loadMore();
				}
			});
			if(savedInstanceState==null || !state.isLoaded()){
				reload();
			}else{
				applyState();
			}
			return view;
		}

		@Override
		public void onDestroyView(){
			list=null;
			emptyView=null;
			errorView=null;
			errorRetryButton=null;
			progressBar=null;
			refreshLayout=null;
			adapter=null;
			super.onDestroyView();
		}

		private void cancelCurrentRequest(){
			if(currentLoadRequest!=null){
				currentLoadRequest.cancel();
				currentLoadRequest=null;
			}
		}

		private void onRefresh(){
			pullToRefreshActive=true;
			reload();
		}

		private void reload(){
			cancelCurrentRequest();
			boolean hadFooter=state.hasFooter();
			ScheduledStateMachine.UiState currentState=state.getUiState();
			boolean keepCurrentState=!statuses.isEmpty()
					|| (pullToRefreshActive && (currentState==ScheduledStateMachine.UiState.EMPTY || currentState==ScheduledStateMachine.UiState.INITIAL_ERROR));
			state.onStartPageOne(keepCurrentState);
			applyState();
			if(hadFooter)
				notifyAdapterChangedSafe();
			startPageRequest(null);
		}

		private void loadMore(){
			if(!state.canStartLoadMore())
				return;
			String maxID=state.getNextMaxID();
			state.onStartLoadMore();
			notifyAdapterChangedSafe();
			startPageRequest(maxID);
		}

		private void retryLoadMore(){
			if(!state.canStartLoadMore())
				return;
			cancelCurrentRequest();
			String maxID=state.getNextMaxID();
			state.onStartLoadMore();
			notifyAdapterChangedSafe();
			startPageRequest(maxID);
		}

		private void notifyAdapterChangedSafe(){
			if(adapter==null)
				return;
			if(list!=null && list.isComputingLayout())
				list.post(()->{
					if(adapter!=null)
						adapter.notifyDataSetChanged();
				});
			else
				adapter.notifyDataSetChanged();
		}

		private void startPageRequest(String maxID){
			final GetScheduledStatuses req=new GetScheduledStatuses(maxID, PAGE_SIZE);
			req.setCallback(new Callback<>(){
						@Override
						public void onSuccess(HeaderPaginationList<ScheduledStatus> result){
							if(currentLoadRequest!=req)
								return;
							currentLoadRequest=null;
							pullToRefreshActive=false;
							if(maxID==null){
								statuses.clear();
								statuses.addAll(result);
								statuses.sort(Comparator.comparing(s->s.scheduledAt));
								state.onPageOneSuccess(statuses.isEmpty(), result.getNextPageMaxID());
							}else{
								statuses.addAll(result);
								statuses.sort(Comparator.comparing(s->s.scheduledAt));
								state.onLoadMoreSuccess(statuses.isEmpty(), result.getNextPageMaxID());
							}
							if(getActivity()==null || list==null || adapter==null)
								return;
							adapter.notifyDataSetChanged();
							applyState();
						}

						@Override
						public void onError(ErrorResponse error){
							if(currentLoadRequest!=req)
								return;
							currentLoadRequest=null;
							pullToRefreshActive=false;
							boolean showToast;
							if(maxID==null){
								boolean hasExisting=!statuses.isEmpty();
								state.onPageOneError(hasExisting);
								showToast=hasExisting;
							}else{
								state.onLoadMoreError();
								showToast=false;
							}
							if(getActivity()==null || list==null || adapter==null)
								return;
							applyState();
							adapter.notifyDataSetChanged();
							if(showToast)
								error.showToast(getActivity());
						}
					});
			currentLoadRequest=req;
			req.exec(accountID);
		}

		private void applyState(){
			if(list==null || progressBar==null || emptyView==null || errorView==null)
				return;
			ScheduledStateMachine.UiState uiState=state.getUiState();
			progressBar.setVisibility(uiState==ScheduledStateMachine.UiState.INITIAL_LOADING && !pullToRefreshActive ? View.VISIBLE : View.GONE);
			list.setVisibility(uiState==ScheduledStateMachine.UiState.CONTENT ? View.VISIBLE : View.GONE);
			emptyView.setVisibility(uiState==ScheduledStateMachine.UiState.EMPTY ? View.VISIBLE : View.GONE);
			errorView.setVisibility(uiState==ScheduledStateMachine.UiState.INITIAL_ERROR ? View.VISIBLE : View.GONE);
			if(refreshLayout!=null){
				if(!pullToRefreshActive && refreshLayout.isRefreshing())
					refreshLayout.setRefreshing(false);
				refreshLayout.setEnabled(uiState!=ScheduledStateMachine.UiState.INITIAL_LOADING || pullToRefreshActive);
			}
		}

		private String rowTitle(ScheduledStatus s){
			String text=s.params!=null ? s.params.text : null;
			if(TextUtils.isEmpty(text))
				return getString(R.string.draft_media_only);
			text=text.trim();
			return text.length()>PREVIEW_MAX_CHARS ? text.substring(0, PREVIEW_MAX_CHARS) : text;
		}

		private String rowSubtitle(ScheduledStatus s){
			// Absolute time against the device clock, relative in parens.
			String abs=UiUtils.formatScheduledDateTime(getActivity(), s.scheduledAt);
			String rel=UiUtils.formatRelativeTimestampAsMinutesAgo(getActivity(), s.scheduledAt, true);
			List<String> parts=new ArrayList<>();
			parts.add(getString(R.string.scheduled_time_relative, abs, rel));
			int images=0, media=0;
			if(s.mediaAttachments!=null){
				for(Attachment a:s.mediaAttachments){
					if(a.type!=null && a.type.isImage())
						images++;
					else
						media++;
				}
			}
			if(images>0)
				parts.add(getResources().getQuantityString(R.plurals.draft_x_images, images, images));
			if(media>0)
				parts.add(getResources().getQuantityString(R.plurals.draft_x_media, media, media));
			return TextUtils.join(" · ", parts);
		}

		private void editScheduled(ScheduledStatus status){
			Activity a=getActivity();
			if(a==null || status==null)
				return;
			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putParcelable("editScheduledStatus", Parcels.wrap(status));
			Nav.go(a, ComposeFragment.class, args);
		}

		private void rescheduleScheduled(ScheduledStatus status){
			Activity a=getActivity();
			if(a==null || status==null)
				return;
			ComposeFragment.showScheduleDateTimePicker(a, status.scheduledAt, when->{
				if(when.equals(status.scheduledAt))
					return;
				new UpdateScheduledStatus(status.id, when)
						.setCallback(new Callback<>(){
							@Override
							public void onSuccess(ScheduledStatus result){
								E.post(new ScheduledStatusUpdatedEvent(status.id, result, accountID));
								Activity act=getActivity();
								if(act!=null && !act.isFinishing()){
									Instant shown=result.scheduledAt!=null ? result.scheduledAt : when;
									new Snackbar.Builder(act)
											.setText(getString(R.string.scheduled_for, UiUtils.formatScheduledDateTime(act, shown)))
											.show();
								}
							}

							@Override
							public void onError(ErrorResponse error){
								if(getActivity()!=null)
									error.showToast(getActivity());
							}
						})
						.wrapProgress(a, R.string.loading, false)
						.exec(accountID);
			});
		}

		private void confirmCancel(ScheduledStatus status){
			if(getActivity()==null)
				return;
			new M3AlertDialogBuilder(getActivity())
					.setTitle(R.string.cancel_scheduled_post)
					.setMessage(R.string.cancel_scheduled_post_message)
					.setPositiveButton(R.string.cancel_scheduled_post_action, (dlg, which)->cancelScheduled(status))
					.setNegativeButton(R.string.keep, null)
					.show();
		}

		private void cancelScheduled(ScheduledStatus s){
			new DeleteScheduledStatus(s.id)
					.setCallback(new Callback<>(){
						@Override
						public void onSuccess(Void result){
							int idx=statuses.indexOf(s);
							if(idx>=0){
								boolean hadFooter=state.hasFooter();
								statuses.remove(idx);
								boolean isEmpty=statuses.isEmpty();
								if(isEmpty)
									cancelCurrentRequest();
								state.onItemRemoved(isEmpty);
								if(adapter!=null){
									if(hadFooter!=state.hasFooter())
										adapter.notifyDataSetChanged();
									else
										adapter.notifyItemRemoved(idx);
								}
								applyState();
							}
						}

						@Override
						public void onError(ErrorResponse error){
							if(getActivity()!=null)
								error.showToast(getActivity());
						}
					})
					.exec(accountID);
		}

		private class ScheduledAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder>{
			private static final int TYPE_ITEM=0;
			private static final int TYPE_FOOTER=1;

			@Override
			public int getItemViewType(int position){
				return position<statuses.size() ? TYPE_ITEM : TYPE_FOOTER;
			}

			@NonNull
			@Override
			public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType){
				LayoutInflater inflater=LayoutInflater.from(parent.getContext());
				if(viewType==TYPE_FOOTER)
					return new FooterHolder(inflater.inflate(R.layout.item_scheduled_footer, parent, false));
				return new ScheduledHolder(inflater.inflate(R.layout.item_scheduled_status, parent, false));
			}

			@Override
			public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position){
				if(holder instanceof FooterHolder footer){
					boolean isError=state.getPaginationState()==ScheduledStateMachine.PaginationState.ERROR;
					footer.progress.setVisibility(isError ? View.GONE : View.VISIBLE);
					footer.errorWrap.setVisibility(isError ? View.VISIBLE : View.GONE);
					footer.retryButton.setOnClickListener(v->retryLoadMore());
					return;
				}
				ScheduledHolder itemHolder=(ScheduledHolder) holder;
				ScheduledStatus s=statuses.get(position);
				itemHolder.title.setText(rowTitle(s));
				itemHolder.subtitle.setText(rowSubtitle(s));
				itemHolder.itemView.setOnClickListener(v->{
					int pos=itemHolder.getAdapterPosition();
					if(pos!=RecyclerView.NO_POSITION && pos<statuses.size())
						editScheduled(statuses.get(pos));
				});
				itemHolder.overflow.setOnClickListener(v->{
					Activity a=getActivity();
					if(a==null)
						return;
					PopupMenu menu=new PopupMenu(a, itemHolder.overflow);
					menu.inflate(R.menu.scheduled_row);
					menu.setOnMenuItemClickListener(item->{
						int pos=itemHolder.getAdapterPosition();
						if(pos!=RecyclerView.NO_POSITION && pos<statuses.size()){
							ScheduledStatus target=statuses.get(pos);
							int id=item.getItemId();
							if(id==R.id.edit)
								editScheduled(target);
							else if(id==R.id.reschedule)
								rescheduleScheduled(target);
							else if(id==R.id.cancel)
								confirmCancel(target);
						}
						return true;
					});
					menu.show();
				});
			}

			@Override
			public int getItemCount(){
				return statuses.size()+(state.hasFooter() ? 1 : 0);
			}
		}

		private static class ScheduledHolder extends RecyclerView.ViewHolder{
			final TextView title, subtitle;
			final ImageButton overflow;

			ScheduledHolder(View itemView){
				super(itemView);
				title=itemView.findViewById(R.id.scheduled_title);
				subtitle=itemView.findViewById(R.id.scheduled_subtitle);
				overflow=itemView.findViewById(R.id.scheduled_overflow);
			}
		}

		private static class FooterHolder extends RecyclerView.ViewHolder{
			final ProgressBar progress;
			final View errorWrap;
			final Button retryButton;

			FooterHolder(View itemView){
				super(itemView);
				progress=itemView.findViewById(R.id.load_more_progress);
				errorWrap=itemView.findViewById(R.id.load_more_error);
				retryButton=itemView.findViewById(R.id.error_retry);
			}
		}
	}
}
