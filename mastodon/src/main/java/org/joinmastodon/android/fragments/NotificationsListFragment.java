package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.NotificationManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.notifications.GetNotificationsPolicy;
import org.joinmastodon.android.api.requests.notifications.SetNotificationsPolicy;
import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.PollUpdatedEvent;
import org.joinmastodon.android.events.RemoveAccountPostsEvent;
import org.joinmastodon.android.model.NotificationType;
import org.joinmastodon.android.model.NotificationTypeFilter;
import org.joinmastodon.android.model.NotificationsPolicy;
import org.joinmastodon.android.model.PaginatedResponse;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.NotificationViewModel;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.adapters.GenericListItemsAdapter;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.utils.NavToolbarUtils;
import org.joinmastodon.android.ui.utils.UnreadNotificationStore;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.viewcontrollers.GenericListItemsViewController;
import org.joinmastodon.android.ui.views.NestedRecyclerScrollView;
import org.joinmastodon.android.utils.ObjectIdComparator;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.V;
import org.joinmastodon.android.api.requests.accounts.GetFollowRequests;
import org.joinmastodon.android.events.FollowRequestHandledEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.GlobalUserPreferences;

public class NotificationsListFragment extends BaseNotificationsListFragment{
	static final int MAX_AUTO_EMPTY_PAGES=4;
	static final long AUTO_REFRESH_TTL_MS=UnreadNotificationStore.REFRESH_TTL_MS;
	static final long NO_REFRESH_TIMESTAMP=Long.MIN_VALUE;

	private boolean onlyMentions;
	private View tabBar;
	private View mentionsTab, allTab;
	private String unreadMarker, realUnreadMarker;
	private MenuItem markAllReadItem;
	private MenuItem filterTypesItem;
	// MAMMUT: port from upstream master — pending follow requests entry point
	private MenuItem followRequestsItem;
	private boolean hasPendingFollowRequests;
	private long lastFollowRequestsCheck;
	private boolean reloadingFromCache;
	private ListItem<Void> requestsItem=new ListItem<>(R.string.filtered_notifications, 0, R.drawable.ic_inventory_2_24px, i->openNotificationRequests());
	private ArrayList<ListItem<Void>> requestsItems=new ArrayList<>();
	private GenericListItemsAdapter<Void> requestsRowAdapter=new GenericListItemsAdapter<>(requestsItems);
	private NotificationsPolicy lastPolicy;
	private APIRequest<?> policyRequest;
	private long lastRefreshElapsedMs=NO_REFRESH_TIMESTAMP;
	private boolean staleFromUnread;
	private int lastObservedUnreadCount=-1;
	private boolean registeringUnreadListener;
	private int unreadInvalidationGeneration;
	private boolean currentLoadIsTop;
	private int currentLoadUnreadGeneration;
	private final UnreadNotificationStore.Listener unreadListener=(count, more)->{
		if(shouldInvalidateForUnreadUpdate(lastObservedUnreadCount, count, registeringUnreadListener)){
			staleFromUnread=true;
			unreadInvalidationGeneration++;
		}
		lastObservedUnreadCount=count;
	};
	private CharSequence defaultEmptyText;
	private boolean usedFilteredEmptyState;
	private int consecutiveEmptyPages;
	private boolean autoPagingEmptyResults;
	private int loadGeneration;

	static boolean shouldAutoRefreshOnShown(boolean canRefreshWithoutUpsettingUser, boolean dataLoading,
			long lastRefreshElapsedMs, long nowElapsedMs, long ttlMs, boolean unreadInvalidated){
		if(!canRefreshWithoutUpsettingUser || dataLoading)
			return false;
		if(unreadInvalidated)
			return true;
		if(lastRefreshElapsedMs==NO_REFRESH_TIMESTAMP)
			return true;
		return (nowElapsedMs-lastRefreshElapsedMs)>=ttlMs;
	}

	static boolean shouldInvalidateForUnreadUpdate(int previousCount, int newCount, boolean isInitialCallback){
		if(isInitialCallback)
			return false;
		if(previousCount<0)
			return newCount>0;
		return newCount>previousCount;
	}

	static boolean shouldShowFilterTypesMenuItem(boolean onlyMentions){
		return !onlyMentions;
	}

	static boolean hasMoreNotifications(String nextMaxID, String previousMaxID){
		if(nextMaxID==null || nextMaxID.isEmpty())
			return false;
		return previousMaxID==null || !nextMaxID.equals(previousMaxID);
	}

	static boolean shouldAutoAdvanceEmptyPage(boolean onlyMentions, boolean hasActiveTypeFilter, boolean pageEmpty, boolean hasMore, int consecutiveEmptyPages){
		return !onlyMentions && hasActiveTypeFilter && pageEmpty && hasMore && consecutiveEmptyPages<MAX_AUTO_EMPTY_PAGES;
	}

	static boolean shouldShowFilteredEmptyState(boolean onlyMentions, boolean dataEmpty, boolean hasActiveTypeFilter){
		return !onlyMentions && dataEmpty && hasActiveTypeFilter;
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setLayout(R.layout.fragment_notifications);
		E.register(this);
		registeringUnreadListener=true;
		UnreadNotificationStore.addListener(unreadListener, accountID);
		registeringUnreadListener=false;
		onlyMentions=AccountSessionManager.get(accountID).isNotificationsMentionsOnly();
		setHasOptionsMenu(true);
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		E.unregister(this);
		UnreadNotificationStore.removeListener(unreadListener);
		if(policyRequest!=null){
			policyRequest.cancel();
			policyRequest=null;
		}
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		if(defaultEmptyText==null && !usedFilteredEmptyState)
			defaultEmptyText=emptyText;
		setTitle(R.string.notifications);
		// MAMMUT: supporting line under the destination title
		setSubtitle(R.string.nav_subtitle_notifications);
	}

	@Override
	protected void doLoadData(int offset, int count){
		boolean isAutoPaging=autoPagingEmptyResults;
		autoPagingEmptyResults=false;
		if(!refreshing && !reloadingFromCache)
			endMark.setVisibility(View.GONE);
		if(offset==0 && !isAutoPaging){
			consecutiveEmptyPages=0;
			loadGeneration++;
			currentLoadIsTop=true;
			currentLoadUnreadGeneration=unreadInvalidationGeneration;
			reloadPolicy();
		}else if(!isAutoPaging){
			currentLoadIsTop=false;
		}
		final int generation=loadGeneration;
		final boolean requestOnlyMentions=onlyMentions;
		EnumSet<NotificationType> excludedTypes=AccountSessionManager.get(accountID).getLocalPreferences().excludedNotificationTypes;
		final boolean hasActiveTypeFilter=!requestOnlyMentions && NotificationTypeFilter.hasActiveFilter(excludedTypes);
		EnumSet<NotificationType> includeTypes=requestOnlyMentions
				? EnumSet.of(NotificationType.MENTION)
				: NotificationTypeFilter.toIncludedTypes(excludedTypes);
		final String requestMaxID=(offset>0 || isAutoPaging) ? maxID : null;
		AccountSessionManager.getInstance()
				.getAccount(accountID).getCacheController()
				.getNotifications(requestMaxID, count, requestOnlyMentions, includeTypes, refreshing && !reloadingFromCache, new SimpleCallback<>(this){
					@Override
					public void onSuccess(PaginatedResponse<List<NotificationViewModel>> result){
						if(getActivity()==null || generation!=loadGeneration)
							return;
						boolean hasMore=hasMoreNotifications(result.maxID, requestMaxID);
						maxID=result.maxID;
						if(shouldAutoAdvanceEmptyPage(requestOnlyMentions, hasActiveTypeFilter, result.items.isEmpty(), hasMore, consecutiveEmptyPages)){
							consecutiveEmptyPages++;
							reloadingFromCache=false;
							if(data.isEmpty() || refreshing){
								autoPagingEmptyResults=true;
								doLoadData(1, count);
							}else{
								onDataLoaded(result.items, true);
								endMark.setVisibility(View.GONE);
								if(list!=null){
									list.post(()->{
										if(getActivity()==null || isDataLoading() || generation!=loadGeneration || !preloader.isMoreAvailable())
											return;
										autoPagingEmptyResults=true;
										preloader.onScrolledToLastItem();
									});
								}
							}
							return;
						}
						if(!result.items.isEmpty())
							consecutiveEmptyPages=0;
						onDataLoaded(result.items, hasMore);
						endMark.setVisibility(hasMore ? View.GONE : View.VISIBLE);
						reloadingFromCache=false;
						if(currentLoadIsTop){
							currentLoadIsTop=false;
							lastRefreshElapsedMs=SystemClock.elapsedRealtime();
							if(unreadInvalidationGeneration==currentLoadUnreadGeneration)
								staleFromUnread=false;
						}
						updateEmptyState();
					}

					@Override
					public void onError(ErrorResponse error){
						if(getActivity()==null || generation!=loadGeneration)
							return;
						reloadingFromCache=false;
						consecutiveEmptyPages=0;
						autoPagingEmptyResults=false;
						currentLoadIsTop=false;
						super.onError(error);
					}
				});
	}

	@Override
	protected void onShown(){
		super.onShown();
		unreadMarker=realUnreadMarker=AccountSessionManager.get(accountID).getLastKnownNotificationsMarker();
		if(shouldAutoRefreshOnShown(
				canRefreshWithoutUpsettingUser(),
				dataLoading,
				lastRefreshElapsedMs,
				SystemClock.elapsedRealtime(),
				AUTO_REFRESH_TTL_MS,
				staleFromUnread)){
			refresh();
		}

		NotificationManager nm=getActivity().getSystemService(NotificationManager.class);
		StatusBarNotification[] activeNotifications=nm.getActiveNotifications();
		String tagPrefix=accountID+"_";
		for(StatusBarNotification sbn:activeNotifications){
			String tag=sbn.getTag();
			if(tag!=null && tag.startsWith(tagPrefix)){
				nm.cancel(tag, sbn.getId());
			}
		}
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		resetUnreadBackground();
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		tabBar=view.findViewById(R.id.tabbar);
		super.onViewCreated(view, savedInstanceState);

		View tabBarItself=view.findViewById(R.id.tabbar_inner);
		tabBarItself.setOutlineProvider(OutlineProviders.roundedRect(20));
		tabBarItself.setClipToOutline(true);

		mentionsTab=view.findViewById(R.id.mentions_tab);
		allTab=view.findViewById(R.id.all_tab);
		mentionsTab.setOnClickListener(this::onTabClick);
		allTab.setOnClickListener(this::onTabClick);
		mentionsTab.setSelected(onlyMentions);
		allTab.setSelected(!onlyMentions);

		NestedRecyclerScrollView scroller=view.findViewById(R.id.scroller);
		scroller.setScrollableChildSupplier(()->list);
		scroller.setTakePriorityOverChildViews(true);
		// MAMMUT: when NestedRecyclerScrollView consumes vertical scroll before RecyclerView
		// enters SCROLL_STATE_DRAGGING, UsableRecyclerView does not cancel its active press
		// highlight on its own; clear it here so scrolling notifications never leaves a
		// translucent white ripple stuck over an item.
		scroller.setOnNestedPreScrollConsumedListener(this::clearListSelectorHighlight);

		list.addItemDecoration(new RecyclerView.ItemDecoration(){
			private Paint paint=new Paint();
			private Rect tmpRect=new Rect();

			{
				paint.setColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3SurfaceVariant));
			}

			@Override
			public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state){
				if(TextUtils.isEmpty(unreadMarker))
					return;
				for(int i=0;i<parent.getChildCount();i++){
					View child=parent.getChildAt(i);
					if(parent.getChildViewHolder(child) instanceof StatusDisplayItem.Holder<?> holder){
						NotificationViewModel n=getNotificationByID(holder.getItemID());
						if(n==null)
							continue;
						String itemID=n.notification.pageMaxId;
						if(ObjectIdComparator.INSTANCE.compare(itemID, unreadMarker)>0){
							parent.getDecoratedBoundsWithMargins(child, tmpRect);
							c.drawRect(tmpRect, paint);
						}
					}
				}
			}
		}, 0);

		// MAMMUT: root destinations carry the avatar/account-switcher entry point.
		// Omit the unread bell chip here because we are already on Notifications.
		if(getParentFragment() instanceof HomeFragment){
			NavToolbarUtils.addAvatarButton(getActivity(), getToolbar(), getParentFragment(), accountID);
		}
	}

	@Override
	protected List<View> getViewsForElevationEffect(){
		ArrayList<View> views=new ArrayList<>(super.getViewsForElevationEffect());
		views.add(tabBar);
		return views;
	}

	@Subscribe
	public void onPollUpdated(PollUpdatedEvent ev){
		if(!ev.accountID.equals(accountID))
			return;
		for(NotificationViewModel ntf:data){
			if(ntf.status==null)
				continue;
			Status contentStatus=ntf.status.getContentStatus();
			if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id)){
				updatePoll(ntf.getID(), ntf.status, ev.poll);
			}
		}
	}

	@Subscribe
	public void onRemoveAccountPostsEvent(RemoveAccountPostsEvent ev){
		if(!ev.accountID.equals(accountID) || ev.isUnfollow)
			return;
		List<NotificationViewModel> toRemove=Stream.concat(data.stream(), preloadedData.stream())
				.filter(n->n.status!=null && n.status.account.id.equals(ev.postsByAccountID))
				.collect(Collectors.toList());
		for(NotificationViewModel n:toRemove){
			removeNotification(n);
		}
		if(!toRemove.isEmpty())
			updateEmptyState();
	}

	@Override
	protected boolean needDividerForExtraItem(View child, View bottomSibling, RecyclerView.ViewHolder holder, RecyclerView.ViewHolder siblingHolder){
		return super.needDividerForExtraItem(child, bottomSibling, holder, siblingHolder) || (siblingHolder!=null && siblingHolder.getAbsoluteAdapterPosition()>=adapter.getItemCount()) || holder.getAbsoluteAdapterPosition()<requestsItems.size();
	}

	private void onTabClick(View v){
		boolean newOnlyMentions=v.getId()==R.id.mentions_tab;
		if(newOnlyMentions==onlyMentions)
			return;
		onlyMentions=newOnlyMentions;
		mentionsTab.setSelected(onlyMentions);
		allTab.setSelected(!onlyMentions);
		updateFilterTypesMenuItem();
		updateEmptyState();
		loadGeneration++;
		consecutiveEmptyPages=0;
		autoPagingEmptyResults=false;
		maxID=null;
		showProgress();
		refreshing=true;
		reloadingFromCache=true;
		loadData(0, 20);
		AccountSessionManager.get(accountID).setNotificationsMentionsOnly(onlyMentions);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.notifications, menu);
		// MAMMUT: search entry point for the notifications root destination
		if(getParentFragment() instanceof HomeFragment)
			inflater.inflate(R.menu.nav_toolbar, menu);
		markAllReadItem=menu.findItem(R.id.mark_all_read);
		filterTypesItem=menu.findItem(R.id.filter_types);
		updateFilterTypesMenuItem();
		MenuItem filters=menu.findItem(R.id.filters);
		filters.setVisible(lastPolicy!=null);
		// MAMMUT: port from upstream master
		MenuItem clear=menu.findItem(R.id.clear_notifications);
		if(clear!=null)
			clear.setVisible(GlobalUserPreferences.enableDeleteNotifications);
		followRequestsItem=menu.findItem(R.id.follow_requests);
		if(followRequestsItem!=null){
			followRequestsItem.setVisible(hasPendingFollowRequests);
		}
		UiUtils.enableOptionsMenuIcons(getActivity(), menu, R.id.filter_types, R.id.follow_requests, R.id.mark_all_read, R.id.nav_search);
		refreshFollowRequestsBadge();
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		int id=item.getItemId();
		if(id==R.id.nav_search){
			// MAMMUT: search entry point moved into the top app bar
			NavToolbarUtils.openDiscover(getActivity(), accountID);
			return true;
		}
		if(id==R.id.mark_all_read){
			markAsRead(true);
		}else if(id==R.id.filter_types){
			if(!onlyMentions)
				showNotificationTypeFilterDialog();
		}else if(id==R.id.filters){
			showFiltersAlert();
		}else if(id==R.id.clear_notifications){
			// MAMMUT: port from upstream master
			UiUtils.confirmDeleteNotification(getActivity(), accountID, null, this::refresh);
		}else if(id==R.id.follow_requests){
			Bundle args=new Bundle();
			args.putString("account", accountID);
			Nav.go(getActivity(), FollowRequestsListFragment.class, args);
		}
		return true;
	}

	// MAMMUT: port from upstream master — show the follow-requests button only when one is pending
	private void refreshFollowRequestsBadge(){
		long now=System.currentTimeMillis();
		if(now-lastFollowRequestsCheck<30_000)
			return;
		lastFollowRequestsCheck=now;
		new GetFollowRequests(null, 1)
				.setCallback(new SimpleCallback<HeaderPaginationList<Account>>(this){
					@Override
					public void onSuccess(HeaderPaginationList<Account> result){
						hasPendingFollowRequests=!result.isEmpty();
						if(followRequestsItem!=null)
							followRequestsItem.setVisible(hasPendingFollowRequests);
					}
				})
				.exec(accountID);
	}

	@Subscribe
	public void onFollowRequestHandled(FollowRequestHandledEvent ev){
		if(!ev.accountID.equals(accountID))
			return;
		lastFollowRequestsCheck=0;
		refreshFollowRequestsBadge();
	}

	@Override
	protected RecyclerView.Adapter getAdapter(){
		MergeRecyclerAdapter mergeAdapter=new MergeRecyclerAdapter();
		mergeAdapter.addAdapter(requestsRowAdapter);
		mergeAdapter.addAdapter(super.getAdapter());
		return mergeAdapter;
	}

	private void markAsRead(boolean force){
		if(data.isEmpty())
			return;
		String id=data.get(0).notification.pageMaxId;
		if(force || ObjectIdComparator.INSTANCE.compare(id, realUnreadMarker)>0){
			// MAMMUT: audit R3 F11 — server-success-only through the shared helper: a failed
			// marker write leaves the local marker, the unread store, and the badge untouched
			NavToolbarUtils.markAllNotificationsReadServerOnly(getActivity(), accountID, id, ()->{
				realUnreadMarker=id;
				if(force && list!=null)
					resetUnreadBackground();
				// MAMMUT: marking read from the notifications screen must also clear the bell
				// chip. The shared helper only commits the server marker; the bell long-press
				// path refreshes the store itself, but this path did not, so the chip lingered.
				// Recompute (not force zero) so a push that landed after the save is kept.
				UnreadNotificationStore.refresh(accountID, true);
			});
		}
	}

	private void resetUnreadBackground(){
		unreadMarker=realUnreadMarker;
		list.invalidate();
	}

	@Override
	public void onRefresh(){
		super.onRefresh();
		resetUnreadBackground();
		AccountSessionManager.get(accountID).reloadNotificationsMarker(m->{
			unreadMarker=realUnreadMarker=m;
			if(list!=null)
				list.invalidate();
		});
	}

	@Override
	public void onAppendItems(List<NotificationViewModel> items){
		super.onAppendItems(items);
		// TODO
		if(data.isEmpty() || data.get(0).getID().equals(realUnreadMarker))
			return;
		for(NotificationViewModel n:items){
			if(ObjectIdComparator.INSTANCE.compare(n.notification.pageMinId, realUnreadMarker)<=0){
				markAsRead(false);
				break;
			}
		}
	}

	private boolean canRefreshWithoutUpsettingUser(){
		// TODO maybe reload notifications the same way we reload the home timelines, i.e. with gaps and stuff
		if(data.size()<=itemsPerPage)
			return true;
		for(int i=list.getChildCount()-1;i>=0;i--){
			if(list.getChildViewHolder(list.getChildAt(i)) instanceof StatusDisplayItem.Holder<?> itemHolder){
				String id=itemHolder.getItemID();
				for(int j=0;j<data.size();j++){
					if(data.get(j).getID().equals(id))
						return j<itemsPerPage; // Can refresh the list without losing scroll position if it is within the first page
				}
			}
		}
		return true;
	}

	private void updatePolicy(NotificationsPolicy policy){
		int count=policy.summary==null ? 0 : policy.summary.pendingRequestsCount;
		boolean isShown=!requestsItems.isEmpty();
		boolean needShow=count>0;
		if(isShown && !needShow){
			requestsItems.clear();
			requestsRowAdapter.notifyItemRemoved(0);
		}else if(!isShown && needShow){
			requestsItem.subtitle=getResources().getQuantityString(R.plurals.x_people_you_may_know, count, count);
			requestsItems.add(requestsItem);
			requestsRowAdapter.notifyItemInserted(0);
		}else if(isShown){
			requestsItem.subtitle=getResources().getQuantityString(R.plurals.x_people_you_may_know, count, count);
			requestsRowAdapter.notifyItemChanged(0);
		}
		lastPolicy=policy;
		invalidateOptionsMenu();
	}

	private void reloadPolicy(){
		if(policyRequest!=null){
			policyRequest.cancel();
			policyRequest=null;
		}
		GetNotificationsPolicy req=new GetNotificationsPolicy();
		policyRequest=req;
		req.setCallback(new Callback<>(){
					@Override
					public void onSuccess(NotificationsPolicy policy){
						if(policyRequest!=req)
							return;
						policyRequest=null;
						if(getActivity()==null)
							return;
						updatePolicy(policy);
					}

					@Override
					public void onError(ErrorResponse errorResponse){
						if(policyRequest==req)
							policyRequest=null;
					}
				})
				.exec(accountID);
	}

	private void updateFilterTypesMenuItem(){
		if(filterTypesItem==null)
			return;
		boolean visible=shouldShowFilterTypesMenuItem(onlyMentions);
		filterTypesItem.setVisible(visible);
		if(!visible)
			return;
		boolean hasActiveFilter=NotificationTypeFilter.hasActiveFilter(
				AccountSessionManager.get(accountID).getLocalPreferences().excludedNotificationTypes);
		filterTypesItem.setIcon(hasActiveFilter
				? R.drawable.ic_filter_notifications_24_badged
				: R.drawable.ic_fluent_filter_24_regular);
	}

	private void updateEmptyState(){
		boolean hasActiveFilter=!onlyMentions && NotificationTypeFilter.hasActiveFilter(
				AccountSessionManager.get(accountID).getLocalPreferences().excludedNotificationTypes);
		if(shouldShowFilteredEmptyState(onlyMentions, data.isEmpty(), hasActiveFilter)){
			setEmptyText(R.string.mo_notifications_empty_filtered);
			setEmptyButtonText(R.string.mo_notification_filter_reset);
			setEmptyButtonVisible(true);
			usedFilteredEmptyState=true;
		}else if(usedFilteredEmptyState){
			setEmptyText(defaultEmptyText);
			setEmptyButtonVisible(false);
			usedFilteredEmptyState=false;
		}
	}

	@Override
	protected void onEmptyViewBtnClick(){
		if(!onlyMentions)
			resetNotificationTypeFilters();
	}

	private void resetNotificationTypeFilters(){
		AccountLocalPreferences lp=AccountSessionManager.get(accountID).getLocalPreferences();
		lp.excludedNotificationTypes=EnumSet.noneOf(NotificationType.class);
		lp.save();
		updateFilterTypesMenuItem();
		updateEmptyState();
		if(!onlyMentions){
			loadGeneration++;
			consecutiveEmptyPages=0;
			autoPagingEmptyResults=false;
			maxID=null;
			showProgress();
			refreshing=true;
			reloadingFromCache=false;
			loadData(0, 20);
		}
	}

	private int getNotificationTypeLabelRes(NotificationType type){
		return switch(type){
			case FAVORITE -> R.string.notification_type_favorite;
			case REBLOG -> R.string.notification_type_reblog;
			case FOLLOW -> R.string.notification_type_follow;
			case FOLLOW_REQUEST -> R.string.sk_follow_requests;
			case POLL -> R.string.notification_type_poll;
			case STATUS -> R.string.notification_type_status;
			case UPDATE -> R.string.sk_notification_type_update;
			case QUOTE -> R.string.notification_type_quote;
			case QUOTED_UPDATE -> R.string.mo_notification_type_quoted_update;
			case MENTION -> R.string.notification_type_mention;
			default -> R.string.notifications;
		};
	}

	private void showNotificationTypeFilterDialog(){
		AccountLocalPreferences lp=AccountSessionManager.get(accountID).getLocalPreferences();
		EnumSet<NotificationType> currentExcluded=NotificationTypeFilter.sanitizeExcluded(lp.excludedNotificationTypes);
		GenericListItemsViewController<NotificationType> controller=new GenericListItemsViewController<>(getActivity());
		ArrayList<CheckableListItem<NotificationType>> checkItems=new ArrayList<>(NotificationTypeFilter.TOGGLEABLE_TYPES.size());
		Button[] saveBtnHolder=new Button[1];
		Button[] resetBtnHolder=new Button[1];
		TextView emptyWarning=new TextView(getActivity());
		emptyWarning.setText(R.string.mo_notification_filter_min_one);
		emptyWarning.setTextAppearance(R.style.m3_body_medium);
		emptyWarning.setTextColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3Error));
		emptyWarning.setPadding(V.dp(24), V.dp(8), V.dp(24), V.dp(4));
		emptyWarning.setVisibility(View.GONE);
		Runnable updateDialogControls=()->{
			boolean anyChecked=false;
			boolean anyUnchecked=false;
			for(CheckableListItem<NotificationType> checkItem:checkItems){
				if(checkItem.checked)
					anyChecked=true;
				else
					anyUnchecked=true;
			}
			if(saveBtnHolder[0]!=null)
				saveBtnHolder[0].setEnabled(anyChecked);
			if(resetBtnHolder[0]!=null)
				resetBtnHolder[0].setEnabled(anyUnchecked);
			emptyWarning.setVisibility(anyChecked ? View.GONE : View.VISIBLE);
		};
		Consumer<CheckableListItem<NotificationType>> toggler=item->{
			item.toggle();
			controller.rebindItem(item);
			updateDialogControls.run();
		};
		ArrayList<ListItem<NotificationType>> items=new ArrayList<>(NotificationTypeFilter.TOGGLEABLE_TYPES.size());
		for(NotificationType type:NotificationTypeFilter.TOGGLEABLE_TYPES){
			CheckableListItem<NotificationType> item=new CheckableListItem<>(
					getString(getNotificationTypeLabelRes(type)),
					null,
					CheckableListItem.Style.CHECKBOX,
					!currentExcluded.contains(type),
					toggler,
					type);
			checkItems.add(item);
			items.add(item);
		}
		controller.setItems(items);
		LinearLayout content=new LinearLayout(getActivity());
		content.setOrientation(LinearLayout.VERTICAL);
		content.addView(controller.getView(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		content.addView(emptyWarning, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		AlertDialog dlg=new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.mo_filter_notifications)
				.setSupportingText(R.string.mo_notification_filter_supporting_text)
				.setView(content)
				.setNeutralButton(R.string.mo_notification_filter_reset, null)
				.setNegativeButton(R.string.cancel, null)
				.setPositiveButton(R.string.save, null)
				.show();
		Button saveBtn=dlg.getButton(Dialog.BUTTON_POSITIVE);
		Button resetBtn=dlg.getButton(Dialog.BUTTON_NEUTRAL);
		saveBtnHolder[0]=saveBtn;
		resetBtnHolder[0]=resetBtn;
		updateDialogControls.run();
		if(resetBtn!=null){
			resetBtn.setOnClickListener(v->{
				for(CheckableListItem<NotificationType> checkItem:checkItems){
					if(!checkItem.checked){
						checkItem.checked=true;
						controller.rebindItem(checkItem);
					}
				}
				updateDialogControls.run();
			});
		}
		saveBtn.setOnClickListener(v->{
			EnumSet<NotificationType> newExcluded=EnumSet.noneOf(NotificationType.class);
			for(CheckableListItem<NotificationType> checkItem:checkItems){
				if(!checkItem.checked){
					newExcluded.add(checkItem.parentObject);
				}
			}
			if(!NotificationTypeFilter.hasAnyToggleableIncluded(newExcluded))
				return;
			lp.excludedNotificationTypes=newExcluded;
			lp.save();
			updateFilterTypesMenuItem();
			dlg.dismiss();
			if(!newExcluded.equals(currentExcluded) && !onlyMentions){
				loadGeneration++;
				consecutiveEmptyPages=0;
				autoPagingEmptyResults=false;
				maxID=null;
				updateEmptyState();
				showProgress();
				refreshing=true;
				reloadingFromCache=false;
				loadData(0, 20);
			}
		});
	}

	private void showFiltersAlert(){
		GenericListItemsViewController<Void> controller=new GenericListItemsViewController<>(getActivity());
		Consumer<CheckableListItem<Void>> toggler=item->{
			item.toggle();
			controller.rebindItem(item);
		};
		CheckableListItem<Void> followingItem, followersItem, newAccountsItem, mentionsItem;
		List<ListItem<Void>> items=List.of(
				followingItem=new CheckableListItem<>(R.string.notification_filter_following, R.string.notification_filter_following_explanation, CheckableListItem.Style.CHECKBOX, lastPolicy.filterNotFollowing, toggler, true),
				followersItem=new CheckableListItem<>(R.string.notification_filter_followers, R.string.notification_filter_followers_explanation, CheckableListItem.Style.CHECKBOX, lastPolicy.filterNotFollowers, toggler, true),
				newAccountsItem=new CheckableListItem<>(R.string.notification_filter_new_accounts, R.string.notification_filter_new_accounts_explanation, CheckableListItem.Style.CHECKBOX, lastPolicy.filterNewAccounts, toggler, true),
				mentionsItem=new CheckableListItem<>(R.string.notification_filter_mentions, R.string.notification_filter_mentions_explanation, CheckableListItem.Style.CHECKBOX, lastPolicy.filterPrivateMentions, toggler, true)
		);
		controller.setItems(items);
		AlertDialog dlg=new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.filter_notifications)
				.setView(controller.getView())
				.setPositiveButton(R.string.save, null)
				.show();
		Button btn=dlg.getButton(Dialog.BUTTON_POSITIVE);
		btn.setOnClickListener(v->{
			UiUtils.showProgressForAlertButton(btn, true);
			NotificationsPolicy newPolicy=new NotificationsPolicy();
			newPolicy.filterNotFollowing=followingItem.checked;
			newPolicy.filterNotFollowers=followersItem.checked;
			newPolicy.filterNewAccounts=newAccountsItem.checked;
			newPolicy.filterPrivateMentions=mentionsItem.checked;
			new SetNotificationsPolicy(newPolicy)
					.setCallback(new Callback<>(){
						@Override
						public void onSuccess(NotificationsPolicy policy){
							if(getActivity()==null)
								return;
							updatePolicy(policy);
							dlg.dismiss();
						}

						@Override
						public void onError(ErrorResponse errorResponse){
							Activity activity=getActivity();
							if(activity==null)
								return;
							UiUtils.showProgressForAlertButton(btn, false);
							errorResponse.showToast(activity);
						}
					})
					.exec(accountID);
		});
	}

	private void openNotificationRequests(){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		Nav.go(getActivity(), NotificationRequestsFragment.class, args);
	}

	// MOSHIDON:
	@Override
	public Uri getWebUri(Uri.Builder base) {
		return base.path(isInstanceAkkoma()
				? "/users/" + getSession().self.username + "/interactions"
				: "/notifications").build();
	}
}
