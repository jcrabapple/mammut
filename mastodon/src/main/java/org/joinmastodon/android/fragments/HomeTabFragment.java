package org.joinmastodon.android.fragments;

import static org.joinmastodon.android.GlobalUserPreferences.reduceMotion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentTransaction;
import android.app.assist.AssistContent;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.SubMenu;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toolbar;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.announcements.GetAnnouncements;
import org.joinmastodon.android.api.requests.lists.GetLists;
import org.joinmastodon.android.api.requests.tags.GetFollowedTags;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.ListCreatedEvent;
import org.joinmastodon.android.events.ListDeletedEvent;
import org.joinmastodon.android.events.ListUpdatedEvent;
import org.joinmastodon.android.events.SelfUpdateStateChangedEvent;
import org.joinmastodon.android.fragments.settings.SettingsMainFragment;
import org.joinmastodon.android.fragments.settings.TimelineViewSettingsFragment;
import org.joinmastodon.android.model.Announcement;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Hashtag;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.FollowList;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.model.TimelineDefinition;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.ExtendedPopupMenu;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.SimpleViewHolder;
import org.joinmastodon.android.ui.sheets.AccountSwitcherSheet;
import org.joinmastodon.android.ui.utils.NavToolbarUtils;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.updater.GithubSelfUpdater;
import org.joinmastodon.android.utils.ElevationOnScrollListener;
import org.joinmastodon.android.utils.ProvidesAssistContent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.fragments.BaseRecyclerFragment;
import me.grishka.appkit.imageloader.ViewImageLoader;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.CubicBezierInterpolator;
import me.grishka.appkit.utils.V;
import me.grishka.appkit.views.FragmentRootLinearLayout;

public class HomeTabFragment extends MastodonToolbarFragment implements ScrollableToTop, HasFab, ProvidesAssistContent, HasElevationOnScrollListener {
	private static final int ANNOUNCEMENTS_RESULT = 654;

	private String accountID;
	private MenuItem announcements, announcementsAction, settingsAction;
	//	private ImageView toolbarLogo;
	private Button toolbarShowNewPostsBtn;
	private boolean newPostsBtnShown;
	private AnimatorSet currentNewPostsAnim;
	private ViewPager2 pager;
	private View switcher;
	private FrameLayout toolbarFrame;
	private ImageView timelineIcon;
	private ImageView collapsedChevron;
	private TextView timelineTitle;
	private PopupMenu switcherPopup;
	private final Map<Integer, FollowList> listItems = new HashMap<>();
	private final Map<Integer, Hashtag> hashtagsItems = new HashMap<>();
	private List<TimelineDefinition> timelinesList;
	private int count;
	private Fragment[] fragments;
	private FrameLayout[] tabViews;
	private TimelineDefinition[] timelines;
	private final Map<Integer, TimelineDefinition> timelinesByMenuItem = new HashMap<>();
	private SubMenu hashtagsMenu, listsMenu;
	private PopupMenu overflowPopup;
	private View overflowActionView = null;
	private boolean announcementsBadged, settingsBadged;
	private ElevationOnScrollListener elevationOnScrollListener;
	private ImageView toolbarAvatar;
	private TextView timelineSubtitle;
	private final PageChangeRegistry pageChangeRegistry=new PageChangeRegistry();

	// TODO: rename this
	private Runnable returnToBeginningOfPager=this::returnToBeginningOfPager;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		E.register(this);
		accountID = getArguments().getString("account");
		timelinesList=AccountSessionManager.get(accountID).getLocalPreferences().timelines;
		assert timelinesList!=null;
		if(timelinesList.isEmpty()) timelinesList=List.of(TimelineDefinition.HOME_TIMELINE);
		count=timelinesList.size();
		fragments=new Fragment[count];
		tabViews=new FrameLayout[count];
		timelines=new TimelineDefinition[count];
		if(!GlobalUserPreferences.toolbarMarquee){
			setTitleMarqueeEnabled(false);
			setSubtitleMarqueeEnabled(false);
		}
	}

	private void returnToBeginningOfPager() {
		pager.setCurrentItem(0);
	}

	@Override
	public void onAttach(Activity activity) {
		super.onAttach(activity);
		setHasOptionsMenu(true);
	}

	@Override
	public View onCreateContentView(LayoutInflater inflater, ViewGroup container, Bundle bundle) {
		FragmentRootLinearLayout rootView = new FragmentRootLinearLayout(getContext());
		rootView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
		FrameLayout view = new FrameLayout(getContext());
		view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
		rootView.addView(view);
		// MAMMUT: the compose FAB was replaced by the navigation FAB owned by HomeFragment;
		// Compose lives in the speed-dial menu now
		pager = new ViewPager2(getContext());
		toolbarFrame = (FrameLayout) LayoutInflater.from(getContext()).inflate(R.layout.home_toolbar, getToolbar(), false);
		// MAMMUT: the unread count lives in the top app bar now that no tab bar carries it
		View unreadChip=toolbarFrame.findViewById(R.id.nav_unread_chip);
		if(unreadChip!=null)
			org.joinmastodon.android.ui.utils.NavToolbarUtils.bindUnreadChip(unreadChip, getParentFragment(), accountID);

		if (fragments[0] == null) {
			Bundle args = new Bundle();
			args.putString("account", accountID);
			args.putBoolean("__is_tab", true);
			args.putBoolean("__disable_fab", true);
			args.putBoolean("onlyPosts", true);

			android.app.FragmentManager cfm = getChildFragmentManager();
			FragmentTransaction transaction = null;
			for (int i = 0; i < count; i++) {
				TimelineDefinition tl = timelinesList.get(i);
				timelines[i] = tl;
				FrameLayout tabView = new FrameLayout(getActivity());
				tabView.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
				tabView.setVisibility(View.GONE);
				tabView.setId(i + 1);
				view.addView(tabView);
				tabViews[i] = tabView;

				// MAMMUT: reuse child timeline fragments restored by ChildFragmentManager
				// across activity.recreate() / process death instead of stacking duplicates.
				Fragment restored = cfm.findFragmentById(i + 1);
				if (restored != null) {
					fragments[i] = restored;
				} else {
					fragments[i] = tl.getFragment();
					Bundle tabArgs = timelines[i].populateArguments(new Bundle(args));
					// MAMMUT: F1 — let the tab fragment find its per-tab view filter definition
					if (timelines[i].supportsViewFilters())
						tabArgs.putInt(StatusListFragment.EXTRA_TIMELINE_DEF_INDEX, i);
					fragments[i].setArguments(tabArgs);
					if (transaction == null)
						transaction = cfm.beginTransaction();
					transaction.add(i + 1, fragments[i]);
				}
			}
			if (transaction != null)
				transaction.commit();
		}

		view.addView(pager, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

		overflowActionView = UiUtils.makeOverflowActionView(getContext());
		overflowPopup = new PopupMenu(getContext(), overflowActionView);
		overflowPopup.setOnMenuItemClickListener(this::onOptionsItemSelected);
		overflowActionView.setOnClickListener(l -> {
			// MAMMUT: F1 — rebuild before showing so the Timeline view item reflects active filters
			updateOverflowMenu();
			overflowPopup.show();
		});
		overflowActionView.setOnTouchListener(overflowPopup.getDragToOpenListener());

		return rootView;
	}

	@SuppressLint("ClickableViewAccessibility")
	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);

		timelineIcon = toolbarFrame.findViewById(R.id.timeline_icon);
		timelineTitle = toolbarFrame.findViewById(R.id.timeline_title);
		timelineSubtitle = toolbarFrame.findViewById(R.id.timeline_subtitle);
		collapsedChevron = toolbarFrame.findViewById(R.id.collapsed_chevron);
		switcher = toolbarFrame.findViewById(R.id.switcher_btn);
		toolbarAvatar=toolbarFrame.findViewById(R.id.toolbar_avatar);
		toolbarAvatar.setOutlineProvider(OutlineProviders.OVAL);
		toolbarAvatar.setClipToOutline(true);
		Account self=AccountSessionManager.getInstance().getAccount(accountID).self;
		ViewImageLoader.loadWithoutAnimation(toolbarAvatar, null, new UrlImageLoaderRequest(self.avatar, V.dp(40), V.dp(40)));
		toolbarAvatar.setOnClickListener(v->NavToolbarUtils.openSelfProfile(getActivity(), accountID));
		toolbarAvatar.setOnLongClickListener(v->{
			if(getParentFragment() instanceof HomeFragment hf){
				new AccountSwitcherSheet(getActivity(), hf).show();
				return true;
			}
			return false;
		});
		switcherPopup = new PopupMenu(getContext(), switcher);
		switcherPopup.setOnMenuItemClickListener(this::onSwitcherItemSelected);
		UiUtils.enablePopupMenuIcons(getContext(), switcherPopup);
		switcher.setOnClickListener(v->switcherPopup.show());
		switcher.setOnTouchListener(switcherPopup.getDragToOpenListener());
		updateSwitcherMenu();

		UiUtils.reduceSwipeSensitivity(pager);
		pager.setUserInputEnabled(!GlobalUserPreferences.disableSwipe);
		pager.setAdapter(new HomePagerAdapter());
		pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
			@Override
			public void onPageSelected(int position){
				if(position!=0) {
					addBackCallback(returnToBeginningOfPager);
				} else {
					removeBackCallback(returnToBeginningOfPager);
				}

				if (!reduceMotion) {
					// setting this here because page transformer appears to fire too late so the
					// animation can appear bumpy, especially when navigating to a further-away tab
					switcher.setScaleY(0.85f);
					switcher.setScaleX(0.85f);
					switcher.setAlpha(0.65f);
				}
				updateSwitcherIcon(position);
				pageChangeRegistry.fire();
				if (!timelines[position].equals(TimelineDefinition.HOME_TIMELINE)) hideNewPostsButton();
				if (fragments[position] instanceof BaseRecyclerFragment<?> page){
					if(!page.loaded && !page.isDataLoading()) page.loadData();
				}
			}
		});

		if (!reduceMotion) {
			pager.setPageTransformer((v, pos) -> {
				if (reduceMotion || tabViews[pager.getCurrentItem()] != v) return;
				float scaleFactor = Math.max(0.85f, 1 - Math.abs(pos) * 0.06f);
				switcher.setScaleY(scaleFactor);
				switcher.setScaleX(scaleFactor);
				switcher.setAlpha(Math.max(0.65f, 1 - Math.abs(pos)));
			});
		}

		updateToolbarLogo();

		ViewTreeObserver vto = getToolbar().getViewTreeObserver();
		if (vto.isAlive()) {
			vto.addOnGlobalLayoutListener(()->{
				Toolbar t=getToolbar();
				if(t==null) return;
				int toolbarWidth=t.getWidth();
				if(toolbarWidth==0) return;

				int toolbarFrameWidth=toolbarFrame.getWidth();
				int actionsWidth=toolbarWidth-toolbarFrameWidth;
				// margin (4) + padding (12) + icon (24) + margin (8) + chevron (16) + padding (12)
				int switcherWidth=V.dp(76);
				FrameLayout parent=((FrameLayout) toolbarShowNewPostsBtn.getParent());
				if(actionsWidth==parent.getPaddingStart()) return;
				int paddingMax=Math.max(actionsWidth, switcherWidth);
				int paddingEnd=(Math.max(0, switcherWidth-actionsWidth));

				// toolbar frame goes from screen edge to beginning of right-aligned option buttons.
				// centering button by applying the same space on the left
				parent.setPaddingRelative(paddingMax, 0, paddingEnd, 0);
				toolbarShowNewPostsBtn.setMaxWidth(toolbarWidth-paddingMax*2);

				switcher.setPivotX(V.dp(28)); // padding + half of icon
				switcher.setPivotY(switcher.getHeight() / 2f);
			});
		}

		elevationOnScrollListener = new ElevationOnScrollListener((FragmentRootLinearLayout) view, getToolbar());

		if(GithubSelfUpdater.needSelfUpdating()){
			updateUpdateState(GithubSelfUpdater.getInstance().getState());
		}

		new GetLists().setCallback(new Callback<>() {
			@Override
			public void onSuccess(List<FollowList> lists) {
				updateList(lists, listItems);
			}

			@Override
			public void onError(ErrorResponse error) {
				error.showToast(getContext());
			}
		}).exec(accountID);

		new GetFollowedTags(null, 200).setCallback(new Callback<>() {
			@Override
			public void onSuccess(HeaderPaginationList<Hashtag> hashtags) {
				AccountSessionManager.get(accountID).updateFollowedHashtagsFromServer(hashtags);
				updateList(hashtags, hashtagsItems);
			}

			@Override
			public void onError(ErrorResponse error) {
				error.showToast(getContext());
			}
		}).exec(accountID);

		new GetAnnouncements(false).setCallback(new Callback<>() {
			@Override
			public void onSuccess(List<Announcement> result) {
				if (getActivity() == null) return;
				announcementsBadged = hasUnreadAnnouncements(result);
				applyAnnouncementsMenuVisibility();
			}

			@Override
			public void onError(ErrorResponse error) {
				// Fail gracefully without blocking timeline loading or crashing the fragment.
			}
		}).exec(accountID);
	}

	public static boolean hasUnreadAnnouncements(List<Announcement> announcements) {
		if (announcements == null || announcements.isEmpty()) return false;
		for (Announcement a : announcements) {
			if (a != null && !a.read) return true;
		}
		return false;
	}

	public static boolean isOverflowAnnouncementsVisible(boolean announcementsBadged) {
		return !announcementsBadged;
	}

	public static boolean isToolbarAnnouncementsActionVisible(boolean announcementsBadged) {
		return announcementsBadged;
	}

	private void applyAnnouncementsMenuVisibility() {
		if (announcements != null) announcements.setVisible(isOverflowAnnouncementsVisible(announcementsBadged));
		if (announcementsAction != null) announcementsAction.setVisible(isToolbarAnnouncementsActionVisible(announcementsBadged));
	}

	public ElevationOnScrollListener getElevationOnScrollListener() {
		return elevationOnScrollListener;
	}

	/**
	 * MAMMUT: HomeFragment re-points the navigation FAB's scroll rule at the pager's
	 * current page whenever it changes. The registry dedupes by identity so a
	 * listener is registered exactly once per instance (R4 F1: re-registration
	 * across view recreations used to fire one callback per registration).
	 */
	public void addPageChangeListener(Runnable listener){
		pageChangeRegistry.add(listener);
	}

	private void onFabClick(View v){
		// MAMMUT: replaced by the navigation FAB's Compose menu entry
	}

	private boolean onFabLongClick(View v) {
		// MAMMUT: replaced by the navigation FAB's Compose menu entry
		return false;
	}

	private void addListsToOverflowMenu() {
		Context ctx = getContext();
		listsMenu.clear();
		listsMenu.getItem().setVisible(listItems.size() > 0);
		UiUtils.insetPopupMenuIcon(ctx, UiUtils.makeBackItem(listsMenu));
		listItems.forEach((id, list) -> {
			MenuItem item = listsMenu.add(Menu.NONE, id, Menu.NONE, list.title);
			item.setIcon(R.drawable.ic_fluent_people_24_regular);
			UiUtils.insetPopupMenuIcon(ctx, item);
		});
	}

	private void addHashtagsToOverflowMenu() {
		Context ctx = getContext();
		hashtagsMenu.clear();
		hashtagsMenu.getItem().setVisible(hashtagsItems.size() > 0);
		UiUtils.insetPopupMenuIcon(ctx, UiUtils.makeBackItem(hashtagsMenu));
		hashtagsItems.entrySet().stream()
				.sorted(Comparator.comparing(x -> x.getValue().name, String.CASE_INSENSITIVE_ORDER))
				.forEach(entry -> {
					MenuItem item = hashtagsMenu.add(Menu.NONE, entry.getKey(), Menu.NONE, entry.getValue().name);
					item.setIcon(R.drawable.ic_fluent_number_symbol_24_regular);
					UiUtils.insetPopupMenuIcon(ctx, item);
				});
	}

	public void updateToolbarLogo(){
		Toolbar toolbar = getToolbar();
		ViewParent parentView = toolbarFrame.getParent();
		if (parentView == toolbar) return;
		if (parentView instanceof Toolbar parentToolbar) parentToolbar.removeView(toolbarFrame);
		toolbar.addView(toolbarFrame, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
		toolbar.setOnClickListener(v->scrollToTop());
		toolbar.setNavigationContentDescription(R.string.back);
		toolbar.setContentInsetsAbsolute(0, toolbar.getContentInsetRight());

		updateSwitcherIcon(pager.getCurrentItem());

		toolbarShowNewPostsBtn=toolbarFrame.findViewById(R.id.show_new_posts_btn);
		toolbarShowNewPostsBtn.setCompoundDrawableTintList(toolbarShowNewPostsBtn.getTextColors());
		if(Build.VERSION.SDK_INT<Build.VERSION_CODES.N) UiUtils.fixCompoundDrawableTintOnAndroid6(toolbarShowNewPostsBtn);
		toolbarShowNewPostsBtn.setOnClickListener(this::onNewPostsBtnClick);

		if(newPostsBtnShown){
			toolbarShowNewPostsBtn.setVisibility(View.VISIBLE);
			collapsedChevron.setVisibility(View.VISIBLE);
			collapsedChevron.setAlpha(1f);
			timelineTitle.setVisibility(View.GONE);
			timelineTitle.setAlpha(0f);
		}else{
			toolbarShowNewPostsBtn.setVisibility(View.INVISIBLE);
			toolbarShowNewPostsBtn.setAlpha(0f);
			collapsedChevron.setVisibility(View.GONE);
			collapsedChevron.setAlpha(0f);
			toolbarShowNewPostsBtn.setScaleX(.8f);
			toolbarShowNewPostsBtn.setScaleY(.8f);
			timelineTitle.setVisibility(View.VISIBLE);
		}
	}

	private void updateOverflowMenu() {
		if(getActivity()==null) return;
		Menu m = overflowPopup.getMenu();
		m.clear();
		overflowPopup.inflate(R.menu.home_overflow);
		announcements = m.findItem(R.id.announcements);
		hashtagsMenu = m.findItem(R.id.hashtags).getSubMenu();
		listsMenu = m.findItem(R.id.lists).getSubMenu();

		applyAnnouncementsMenuVisibility();

		settingsAction.setVisible(settingsBadged);

		addListsToOverflowMenu();
		addHashtagsToOverflowMenu();

		// MAMMUT: F1 — per-tab view filters: hide the action for tabs that don't support it and
		// annotate it with the active filters so it's obvious the tab is filtered.
		if(pager!=null){
			// MAMMUT: Catch up — only the Home tab has a home timeline to catch up
			// on; offering it on lists/hashtags/custom tabs would fetch data that
			// is not that tab's (docs/CATCH-UP-SPEC.md §1).
			MenuItem catchUp=m.findItem(R.id.catch_up);
			MenuItem topLinks=m.findItem(R.id.top_links);
			TimelineDefinition current=timelines[pager.getCurrentItem()];
			boolean isHome=current.getType()==TimelineDefinition.TimelineType.HOME;
			catchUp.setVisible(isHome);
			topLinks.setVisible(isHome && GlobalUserPreferences.topLinksEnabled);
			MenuItem timelineView=m.findItem(R.id.timeline_view);
			timelineView.setVisible(current.supportsViewFilters());
			if(current.hasActiveViewFilters()){
				ArrayList<String> activeFilters=new ArrayList<>(3);
				if(current.isMediaOnly())
					activeFilters.add(getString(R.string.timeline_view_label_media_only));
				if(!current.isShowBoosts())
					activeFilters.add(getString(R.string.timeline_view_label_no_boosts));
				if(!current.isShowReplies())
					activeFilters.add(getString(R.string.timeline_view_label_no_replies));
				timelineView.setTitle(getString(R.string.timeline_view_menu_active, TextUtils.join(", ", activeFilters)));
			}else{
				timelineView.setTitle(R.string.timeline_view);
			}
		}

		// MAMMUT: icon + label-spacer pass runs last. It rewrites each item's title with spacer
			// spans, so any setTitle() after it leaves that row's label flush against the icon.
		UiUtils.enablePopupMenuIcons(getContext(), overflowPopup);

		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P && !UiUtils.isEMUI() && !UiUtils.isMagic())
			m.setGroupDividerEnabled(true);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.home_custom, menu);

		menu.findItem(R.id.overflow).setActionView(overflowActionView);
		announcementsAction = menu.findItem(R.id.announcements_action);
		settingsAction = menu.findItem(R.id.settings_action);

		updateOverflowMenu();
	}

	private <T> void updateList(List<T> addItems, Map<Integer, T> items) {
		if (addItems.size() == 0 || getActivity() == null) return;
		for (int i = 0; i < addItems.size(); i++) items.put(View.generateViewId(), addItems.get(i));
		updateOverflowMenu();
	}

	private void updateSwitcherMenu() {
		Menu switcherMenu = switcherPopup.getMenu();
		switcherMenu.clear();
		timelinesByMenuItem.clear();

		for (TimelineDefinition tl : timelines) {
			int menuItemId = View.generateViewId();
			timelinesByMenuItem.put(menuItemId, tl);
			MenuItem item = switcherMenu.add(0, menuItemId, 0, tl.getTitle(getContext()));
			item.setIcon(tl.getIcon().iconRes);
		}

		UiUtils.enablePopupMenuIcons(getContext(), switcherPopup);
	}

	private boolean onSwitcherItemSelected(MenuItem item) {
		int id = item.getItemId();

		Bundle args = new Bundle();
		args.putString("account", accountID);

		if (id == R.id.menu_back) {
			switcher.post(() -> switcherPopup.show());
			return true;
		}

		TimelineDefinition tl = timelinesByMenuItem.get(id);
		if (tl != null) {
			for (int i = 0; i < timelines.length; i++) {
				if (timelines[i] == tl) {
					navigateTo(i);
					return true;
				}
			}
		}

		return false;
	}

	private void navigateTo(int i) {
		navigateTo(i, !reduceMotion);
	}

	private void navigateTo(int i, boolean smooth) {
		pager.setCurrentItem(i, smooth);
		updateSwitcherIcon(i);
	}

	@Override
	public void showFab() {
		// MAMMUT: the navigation FAB is owned by HomeFragment
	}

	@Override
	public void hideFab() {
		// MAMMUT: the navigation FAB is owned by HomeFragment
	}

	@Override
	public boolean isScrolling() {
		return false;
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (elevationOnScrollListener != null) elevationOnScrollListener.setViews(getToolbar());
	}

	private void updateSwitcherIcon(int i) {
		timelineIcon.setImageResource(timelines[i].getIcon().iconRes);
		timelineTitle.setText(timelines[i].getTitle(getContext()));
		// MAMMUT: supporting line for the core timelines ("Home / Your timeline", ...)
		int subtitleRes=switch(timelines[i].getType()){
			case HOME -> R.string.nav_subtitle_home;
			case LOCAL -> R.string.nav_subtitle_local;
			case FEDERATED -> R.string.nav_subtitle_federated;
			default -> 0;
		};
		if(subtitleRes!=0){
			timelineSubtitle.setText(subtitleRes);
			timelineSubtitle.setVisibility(View.VISIBLE);
		}else{
			timelineSubtitle.setVisibility(View.GONE);
		}
		if(elevationOnScrollListener != null && getCurrentFragment() instanceof IsOnTop f) {
			// FIXME: make this work again
//			elevationOnScrollListener.handleScroll(getContext(), f.isOnTop());
		}
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(item.getItemId()==R.id.nav_search){
			// MAMMUT: search entry point moved into the top app bar
			NavToolbarUtils.openDiscover(getActivity(), accountID);
			return true;
		}
		Bundle args=new Bundle();
		args.putString("account", accountID);
		int id = item.getItemId();
		FollowList list;
		Hashtag hashtag;

		if (item.getItemId() == R.id.menu_back) {
			getToolbar().post(() -> overflowPopup.show());
			return true;
		} else if (id == R.id.settings_action) {
			if (GithubSelfUpdater.needSelfUpdating()
					&& GithubSelfUpdater.getInstance() != null
					&& GithubSelfUpdater.getInstance().getUpdateInfo() != null) {
				org.joinmastodon.android.ui.UpdateDialogController.show(getActivity());
			} else {
				Nav.go(getActivity(), SettingsMainFragment.class, args);
			}
		} else if (id == R.id.announcements || id == R.id.announcements_action) {
			Nav.goForResult(getActivity(), AnnouncementsFragment.class, args, ANNOUNCEMENTS_RESULT, this);
		} else if (id == R.id.edit_timelines) {
			Nav.go(getActivity(), EditTimelinesFragment.class, args);
		} else if (id == R.id.timeline_view) {
			// MAMMUT: F1 — view filters for the currently visible tab
			args.putInt(StatusListFragment.EXTRA_TIMELINE_DEF_INDEX, pager.getCurrentItem());
			Nav.go(getActivity(), TimelineViewSettingsFragment.class, args);
		} else if (id == R.id.catch_up) {
			// MAMMUT: Catch up — bounded reading view for the currently visible tab
			args.putInt(StatusListFragment.EXTRA_TIMELINE_DEF_INDEX, pager.getCurrentItem());
			Nav.go(getActivity(), CatchUpFragment.class, args);
		} else if (id == R.id.top_links) {
			// MAMMUT: Top links — client-side Nuzzel view of links shared in Home
			Nav.go(getActivity(), TopLinksFragment.class, args);
		} else if ((list = listItems.get(id)) != null) {
			args.putString("listID", list.id);
			args.putString("listTitle", list.title);
			args.putBoolean("listIsExclusive", list.exclusive);
			if (list.repliesPolicy != null) args.putInt("repliesPolicy", list.repliesPolicy.ordinal());
			Nav.go(getActivity(), ListTimelineCustomFragment.class, args);
		} else if ((hashtag = hashtagsItems.get(id)) != null) {
			UiUtils.openHashtagTimeline(getContext(), accountID, hashtag);
		}
		return true;
	}

	@Override
	public void scrollToTop(){
		if (((IsOnTop) fragments[pager.getCurrentItem()]).isOnTop() &&
				GlobalUserPreferences.doubleTapToSwipe && !newPostsBtnShown) {
			int nextPage = (pager.getCurrentItem() + 1) % count;
			navigateTo(nextPage);
			return;
		}
		((ScrollableToTop) fragments[pager.getCurrentItem()]).scrollToTop();
	}

	public void hideNewPostsButton(){
		if(!newPostsBtnShown)
			return;
		newPostsBtnShown=false;
		if(currentNewPostsAnim!=null){
			currentNewPostsAnim.cancel();
		}
		timelineTitle.setVisibility(View.VISIBLE);
		AnimatorSet set=new AnimatorSet();
		set.playTogether(
				ObjectAnimator.ofFloat(timelineTitle, View.ALPHA, 1f),
				ObjectAnimator.ofFloat(timelineTitle, View.SCALE_X, 1f),
				ObjectAnimator.ofFloat(timelineTitle, View.SCALE_Y, 1f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.ALPHA, 0f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.SCALE_X, .8f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.SCALE_Y, .8f),
				ObjectAnimator.ofFloat(collapsedChevron, View.ALPHA, 0f)
		);
		set.setDuration(reduceMotion ? 0 : 300);
		set.setInterpolator(CubicBezierInterpolator.DEFAULT);
		set.addListener(new AnimatorListenerAdapter(){
			@Override
			public void onAnimationEnd(Animator animation){
				toolbarShowNewPostsBtn.setVisibility(View.INVISIBLE);
				collapsedChevron.setVisibility(View.GONE);
				currentNewPostsAnim=null;
			}
		});
		currentNewPostsAnim=set;
		set.start();
	}

	public void showNewPostsButton(){
		if(newPostsBtnShown || pager == null || !timelines[pager.getCurrentItem()].equals(TimelineDefinition.HOME_TIMELINE))
			return;
		newPostsBtnShown=true;
		if(currentNewPostsAnim!=null){
			currentNewPostsAnim.cancel();
		}
		toolbarShowNewPostsBtn.setVisibility(View.VISIBLE);
		collapsedChevron.setVisibility(View.VISIBLE);
		AnimatorSet set=new AnimatorSet();
		set.playTogether(
				ObjectAnimator.ofFloat(timelineTitle, View.ALPHA, 0f),
				ObjectAnimator.ofFloat(timelineTitle, View.SCALE_X, .8f),
				ObjectAnimator.ofFloat(timelineTitle, View.SCALE_Y, .8f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.ALPHA, 1f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.SCALE_X, 1f),
				ObjectAnimator.ofFloat(toolbarShowNewPostsBtn, View.SCALE_Y, 1f),
				ObjectAnimator.ofFloat(collapsedChevron, View.ALPHA, 1f)
		);
		set.setDuration(reduceMotion ? 0 : 300);
		set.setInterpolator(CubicBezierInterpolator.DEFAULT);
		set.addListener(new AnimatorListenerAdapter(){
			@Override
			public void onAnimationEnd(Animator animation){
				timelineTitle.setVisibility(View.GONE);
				currentNewPostsAnim=null;
			}
		});
		currentNewPostsAnim=set;
		set.start();
	}

	public boolean isNewPostsBtnShown() {
		return newPostsBtnShown;
	}

	private void onNewPostsBtnClick(View view) {
		if(newPostsBtnShown){
			scrollToTop();
			hideNewPostsButton();
		}
	}

	@Override
	public void onFragmentResult(int reqCode, boolean success, Bundle result){
		if (reqCode == ANNOUNCEMENTS_RESULT && success) {
			announcementsBadged = false;
			applyAnnouncementsMenuVisibility();
		}
	}

	private void updateUpdateState(GithubSelfUpdater.UpdateState state){
		settingsBadged = org.joinmastodon.android.updater.UpdatePromptPolicy.hasActionableUpdate(state);
		if(settingsAction != null) {
			settingsAction.setVisible(settingsBadged);
		}
	}

	@Subscribe
	public void onSelfUpdateStateChanged(SelfUpdateStateChangedEvent ev){
		updateUpdateState(ev.state);
	}

	@Subscribe
	public void onStatusDisplaySettingsChanged(org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent ev){
		if(pager!=null)
			pager.setUserInputEnabled(!GlobalUserPreferences.disableSwipe);
	}

//	@Override
//	public boolean onBackPressed(){
//		if(pager.getCurrentItem() > 0){
//			navigateTo(0);
//			return true;
//		}
//		return false;
//	}

	@Override
	public void onDestroyView(){
		super.onDestroyView();
		if (overflowPopup != null) {
			overflowPopup.dismiss();
			overflowPopup = null;
		}
		if (switcherPopup != null) {
			switcherPopup.dismiss();
			switcherPopup = null;
		}
	}

	@Override
	public void onDestroy(){
		E.unregister(this);
		super.onDestroy();
	}

	@Override
	protected void onShown() {
		super.onShown();
		Object timelines = AccountSessionManager.get(accountID).getLocalPreferences().timelines;
		if (timelines != null && timelinesList!= timelines) UiUtils.restartApp();
		if (pager != null) pager.setUserInputEnabled(!GlobalUserPreferences.disableSwipe);
		if (overflowPopup != null) updateOverflowMenu();
	}

	@Override
	public void onViewStateRestored(Bundle savedInstanceState) {
		super.onViewStateRestored(savedInstanceState);
		if (savedInstanceState == null) return;
		navigateTo(savedInstanceState.getInt("selectedTab"), false);
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (pager != null)
			outState.putInt("selectedTab", pager.getCurrentItem());
	}

	@Subscribe
	public void onListDeletedEvent(ListDeletedEvent event) {
		if (event.accountID != null && !event.accountID.equals(accountID)) return;
		handleListEvent(listItems, l -> l.id.equals(event.listID), false, null);
	}

	@Subscribe
	public void onListUpdatedEvent(ListUpdatedEvent event) {
		if (event.accountID != null && !event.accountID.equals(accountID)) return;
		if (event.list == null) return;
		handleListEvent(listItems, l -> l.id.equals(event.list.id), true, () -> event.list);
	}

	@Subscribe
	public void onListCreatedEvent(ListCreatedEvent event) {
		handleListEvent(listItems, l -> l.id.equals(event.list.id), true, () -> {
			FollowList list = new FollowList();
			list.id = event.list.id;
			list.title = event.list.title;
			list.repliesPolicy = event.list.repliesPolicy;
			return list;
		});
	}

	private <T> void handleListEvent(
			Map<Integer, T> existingThings,
			Predicate<T> matchExisting,
			boolean shouldBeInList,
			Supplier<T> makeNewThing
	) {
		Optional<Map.Entry<Integer, T>> existingThing = existingThings.entrySet().stream()
				.filter(e -> matchExisting.test(e.getValue())).findFirst();
		if (shouldBeInList) {
			existingThings.put(existingThing.isPresent()
					? existingThing.get().getKey() : View.generateViewId(), makeNewThing.get());
			updateOverflowMenu();
		} else if (existingThing.isPresent() && !shouldBeInList) {
			existingThings.remove(existingThing.get().getKey());
			updateOverflowMenu();
		}
	}

//	public void rebuildAllDisplayItems(){
//		displayItems.clear();
//		for(T item:data){
//			displayItems.addAll(buildDisplayItems(item));
//		}
//		adapter.notifyDataSetChanged();
//	}

	public Collection<Hashtag> getHashtags() {
		return hashtagsItems.values();
	}

	/** MAMMUT: which timeline the pager is showing, so the FAB menu can highlight it. */
	public TimelineDefinition.TimelineType getCurrentTimelineType(){
		if(timelines==null || pager==null)
			return TimelineDefinition.TimelineType.HOME;
		int pos=pager.getCurrentItem();
		return pos>=0 && pos<timelines.length ? timelines[pos].getType() : TimelineDefinition.TimelineType.HOME;
	}

	/** MAMMUT: select the page showing this timeline type, if the account has one. */
	public boolean selectTimelineType(TimelineDefinition.TimelineType type){
		if(timelines==null || pager==null)
			return false;
		for(int i=0;i<timelines.length;i++){
			if(timelines[i].getType()==type){
				if(pager.getCurrentItem()!=i)
					pager.setCurrentItem(i, false);
				return true;
			}
		}
		return false;
	}

	public Fragment getCurrentFragment() {
		if (pager == null || fragments == null)
			return null;
		int pos = pager.getCurrentItem();
		return pos >= 0 && pos < fragments.length ? fragments[pos] : null;
	}

	public View getFab() {
		// MAMMUT: the compose FAB was replaced by the navigation FAB owned by HomeFragment
		return null;
	}

	@Override
	public void onProvideAssistContent(AssistContent assistContent) {
		callFragmentToProvideAssistContent(fragments[pager.getCurrentItem()], assistContent);
	}

	private class HomePagerAdapter extends RecyclerView.Adapter<SimpleViewHolder> {
		@NonNull
		@Override
		public SimpleViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			FrameLayout tabView = tabViews[viewType % getItemCount()];
			ViewGroup tabParent = (ViewGroup) tabView.getParent();
			if (tabParent != null) tabParent.removeView(tabView);
			tabView.setVisibility(View.VISIBLE);
			return new SimpleViewHolder(tabView);
		}

		@Override
		public void onBindViewHolder(@NonNull SimpleViewHolder holder, int position){}

		@Override
		public int getItemCount(){
			return count;
		}

		@Override
		public int getItemViewType(int position){
			return position;
		}
	}

	/**
	 * R4 F1 — identity-deduping registry for the pager's page-change listeners.
	 *
	 * HomeFragment registers one listener per HomeTabFragment instance; without the
	 * dedupe, a registration repeated across view recreations (each of which used to
	 * create a fresh lambda) accumulated, and one swipe fired as many callbacks as
	 * the fragment had been recreated.
	 */
	static final class PageChangeRegistry{
		private final List<Runnable> listeners=new ArrayList<>();

		boolean add(Runnable listener){
			if(listeners.contains(listener))
				return false;
			listeners.add(listener);
			return true;
		}

		int size(){
			return listeners.size();
		}

		void fire(){
			for(Runnable r:List.copyOf(listeners))
				r.run();
		}
	}
}
