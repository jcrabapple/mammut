package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.PollUpdatedEvent;
import org.joinmastodon.android.events.RemoveAccountPostsEvent;
import org.joinmastodon.android.events.StatusCreatedEvent;
import org.joinmastodon.android.events.StatusDeletedEvent;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.fragments.settings.SettingsLinksFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.TopLinksGrouping;
import org.joinmastodon.android.ui.displayitems.CatchUpFooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.CatchUpProgressStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.FooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.LinkCardStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.MediaGridStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.SpoilerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkDividerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkExpandStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkSectionHeaderStatusDisplayItem;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.grishka.appkit.Nav;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: Opt-in client-side "Top links" (Nuzzel-style) digest view for the Home timeline.
 * Scans a configurable window (12h / 24h / 48h) of Home posts locally, canonicalizes and
 * deduplicates external URLs, ranks multi-sharer links first, and stacks each person's
 * commentary beneath an elevated article card.
 */
public class TopLinksFragment extends HomeSnapshotFillFragment{
	private static final int INITIAL_COMMENTS_PER_CARD=2;

	private final Set<String> expandedLinkKeys=new HashSet<>();
	private boolean singleSharedCollapsed=false;
	private boolean showSingleSharedOverride=false;

	private int activeWindowHours=24;
	private boolean activeIncludeBoosts=true;
	private boolean activeMultiSharerOnly=false;
	private int activeMaxPosts=400;
	private int activeRequestCeiling=10;

	private TopLinksGrouping.Result lastResult;

	private TextView scopeLine, summaryLine;
	private TextView emptySubtitle;
	private Button emptySecondaryButton;

	public TopLinksFragment(){
		setLayout(R.layout.fragment_top_links);
		setListLayoutId(R.layout.fragment_catch_up_list);
		eventListener=new TopLinksEventListener();
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		setTitle(R.string.top_links);
		setHasOptionsMenu(true);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.top_links, menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(item.getItemId()==R.id.top_links_settings){
			Bundle args=new Bundle();
			args.putString("account", accountID);
			Nav.go(getActivity(), SettingsLinksFragment.class, args);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		list.setPadding(list.getPaddingLeft(), V.dp(4), list.getPaddingRight(), V.dp(24));

		scopeLine=view.findViewById(R.id.top_links_scope);
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P && scopeLine!=null)
			scopeLine.setAccessibilityHeading(true);
		summaryLine=view.findViewById(R.id.top_links_summary);
		loadingStatus=view.findViewById(R.id.top_links_loading_status);
		loadingProgress=view.findViewById(R.id.top_links_loading_progress);

		if(emptyView!=null){
			emptySubtitle=emptyView.findViewById(R.id.empty_subtitle);
			emptySecondaryButton=emptyView.findViewById(R.id.empty_button_secondary);
			if(emptySecondaryButton!=null){
				emptySecondaryButton.setText(R.string.top_links_load_older);
				emptySecondaryButton.setOnClickListener(v->loadOlderPosts());
			}
		}
		syncPreferencesSnapshot();
		updateScopeAndSummary();
		startFill();
	}

	@Override
	protected void onShown(){
		super.onShown();
		int newWindowHours=GlobalUserPreferences.normalizeTopLinksWindowHours(GlobalUserPreferences.topLinksWindowHours);
		boolean newIncludeBoosts=GlobalUserPreferences.topLinksIncludeBoosts;
		boolean newMultiOnly=GlobalUserPreferences.topLinksMultiSharerOnly;
		if(newWindowHours!=activeWindowHours){
			startFill();
		}else if(newIncludeBoosts!=activeIncludeBoosts || newMultiOnly!=activeMultiSharerOnly){
			activeIncludeBoosts=newIncludeBoosts;
			if(newMultiOnly!=activeMultiSharerOnly){
				activeMultiSharerOnly=newMultiOnly;
				showSingleSharedOverride=false;
			}
			if(loaded && !fillRunning){
				buildList();
			}else{
				updateScopeAndSummary();
			}
		}
	}

	private void syncPreferencesSnapshot(){
		activeWindowHours=GlobalUserPreferences.normalizeTopLinksWindowHours(GlobalUserPreferences.topLinksWindowHours);
		activeIncludeBoosts=GlobalUserPreferences.topLinksIncludeBoosts;
		activeMultiSharerOnly=GlobalUserPreferences.topLinksMultiSharerOnly;
		activeRequestCeiling=activeWindowHours>=48 ? 15 : 10;
		activeMaxPosts=activeRequestCeiling*PAGE_SIZE;
	}

	@Override
	protected void onResetBeforeFill(){
		syncPreferencesSnapshot();
		expandedLinkKeys.clear();
		singleSharedCollapsed=false;
		showSingleSharedOverride=false;
		lastResult=null;
	}

	@Override
	protected long computeFillCutoff(long now){
		return now-(activeWindowHours*60L*60L*1000L);
	}

	@Override
	protected int getMaxPosts(){
		return activeMaxPosts;
	}

	@Override
	protected int getRequestCeiling(){
		return activeRequestCeiling;
	}

	@Override
	protected void onFillPageProgress(){
		updateScopeAndSummary();
	}

	@Override
	protected int getFetchingStringRes(){
		return R.string.top_links_fetching;
	}

	@Override
	protected int getFetchingProgressPluralsRes(){
		return R.plurals.top_links_fetching_progress;
	}

	@Override
	protected int getErrorHintRes(){
		return R.string.top_links_error_hint;
	}

	private boolean isHidingSingleSharerLinks(){
		return activeMultiSharerOnly && !showSingleSharedOverride;
	}

	private int shownLinkCount(TopLinksGrouping.Result result){
		if(result==null)
			return 0;
		return isHidingSingleSharerLinks() ? result.multiSharedCount : result.totalLinkCount;
	}

	@Override
	protected void buildList(){
		if(getActivity()==null)
			return;
		displayItems.clear();
		TopLinksGrouping.Result result=TopLinksGrouping.group(data, activeIncludeBoosts);
		lastResult=result;
		updateScopeAndSummary();

		boolean hideSingle=isHidingSingleSharerLinks();
		boolean hasMulti=!result.multiShared.isEmpty();
		boolean hasVisibleSingle=!hideSingle && !result.singleShared.isEmpty();
		boolean hasVisibleLinks=hasMulti || hasVisibleSingle;

		ArrayList<Integer> cardOf=new ArrayList<>();
		if(hasVisibleLinks){
			int groupIndex=0;

			if(hasMulti){
				if(hasVisibleSingle){
					String multiCount=getResources().getQuantityString(R.plurals.top_links_count, result.multiShared.size(), result.multiShared.size());
					displayItems.add(new TopLinkSectionHeaderStatusDisplayItem(
							"toplinks_section_multi",
							this,
							getActivity(),
							getString(R.string.top_links_section_multi),
							multiCount,
							false,
							false,
							null));
					cardOf.add(-1);
				}
				for(TopLinksGrouping.LinkGroup g:result.multiShared){
					addLinkGroupCard(g, groupIndex++, cardOf);
				}
			}

			if(hasVisibleSingle){
				if(hasMulti){
					String singleCount=getResources().getQuantityString(R.plurals.top_links_count, result.singleShared.size(), result.singleShared.size());
					displayItems.add(new TopLinkSectionHeaderStatusDisplayItem(
							"toplinks_section_more",
							this,
							getActivity(),
							getString(R.string.top_links_section_more),
							singleCount,
							true,
							singleSharedCollapsed,
							()->{
								singleSharedCollapsed=!singleSharedCollapsed;
								buildList();
							}));
					cardOf.add(-1);
				}
				if(!hasMulti || !singleSharedCollapsed){
					for(TopLinksGrouping.LinkGroup g:result.singleShared){
						addLinkGroupCard(g, groupIndex++, cardOf);
					}
				}
			}
			addTrailingRow(result);
		}else if(pendingRetry!=null || extensionRunning){
			addTrailingRow(result);
		}

		while(cardOf.size()<displayItems.size())
			cardOf.add(-1);
		int[] groups=new int[cardOf.size()];
		for(int i=0;i<groups.length;i++)
			groups[i]=cardOf.get(i);
		if(cardDecoration!=null)
			cardDecoration.setGroups(groups);
		adapter.notifyDataSetChanged();
		updateEmptyView(result);
	}

	private void addLinkGroupCard(TopLinksGrouping.LinkGroup g, int cardId, ArrayList<Integer> cardOf){
		int sharerCount=g.getUniqueSharerCount();
		String summaryText=formatSharerSummary(g.sharers);
		String pillText=sharerCount>=2
				? getResources().getQuantityString(R.plurals.top_links_sharer_count, sharerCount, sharerCount)
				: null;

		displayItems.add(new TopLinkHeaderStatusDisplayItem(
				"toplink_header_"+g.canonicalKey,
				this,
				getActivity(),
				g.sharers,
				summaryText,
				sharerCount,
				pillText));
		cardOf.add(cardId);

		LinkCardStatusDisplayItem heroCard=new LinkCardStatusDisplayItem(
				"toplink_card_"+g.canonicalKey,
				this,
				getActivity(),
				g.card,
				null,
				accountID);
		heroCard.fullWidth=true;
		heroCard.leadingInsetPx=V.dp(16);
		heroCard.elevatedInnerSurface=true;
		heroCard.openDirectInBrowser=true;
		heroCard.readLaterStatus=g.posts.isEmpty() ? null : g.posts.get(0);
		displayItems.add(heroCard);
		cardOf.add(cardId);

		boolean expanded=expandedLinkKeys.contains(g.canonicalKey);
		int visiblePosts=expanded ? g.posts.size() : Math.min(INITIAL_COMMENTS_PER_CARD, g.posts.size());
		for(int i=0;i<visiblePosts;i++){
			if(i>0){
				displayItems.add(new TopLinkDividerStatusDisplayItem(
						"toplink_div_"+g.canonicalKey+"_"+i,
						this,
						getActivity()));
				cardOf.add(cardId);
			}
			Status s=g.posts.get(i);
			List<StatusDisplayItem> postItems=buildDisplayItems(s, StatusDisplayItem.FLAG_NO_LINK_CARD | StatusDisplayItem.FLAG_FULL_WIDTH);
			populateNestedQuotes(postItems);
			for(StatusDisplayItem di:postItems){
				adjustCardItemInsets(di);
			}
			displayItems.addAll(postItems);
			for(int k=0;k<postItems.size();k++)
				cardOf.add(cardId);
		}

		int hiddenCount=g.posts.size()-visiblePosts;
		if(g.posts.size()>INITIAL_COMMENTS_PER_CARD){
			String toggleLabel=expanded
					? getString(R.string.top_links_show_fewer)
					: getResources().getQuantityString(R.plurals.top_links_show_more, hiddenCount, hiddenCount);
			displayItems.add(new TopLinkExpandStatusDisplayItem(
					"toplink_expand_"+g.canonicalKey,
					this,
					getActivity(),
					toggleLabel,
					expanded,
					()->{
						if(expandedLinkKeys.contains(g.canonicalKey))
							expandedLinkKeys.remove(g.canonicalKey);
						else
							expandedLinkKeys.add(g.canonicalKey);
						buildList();
					}));
			cardOf.add(cardId);
		}
	}

	private void adjustCardItemInsets(StatusDisplayItem di){
		if(di instanceof MediaGridStatusDisplayItem mg){
			mg.leadingInsetPx=V.dp(16);
		}else if(di instanceof FooterStatusDisplayItem f){
			f.leadingInsetPx=V.dp(8);
		}else if(di instanceof FediScrobblePillStatusDisplayItem p){
			p.leadingInsetPx=V.dp(16);
		}else if(di instanceof SpoilerStatusDisplayItem sp){
			for(StatusDisplayItem sub:sp.contentItems){
				adjustCardItemInsets(sub);
			}
		}
	}

	private String formatSharerSummary(List<Account> sharers){
		if(sharers.isEmpty())
			return "";
		if(sharers.size()==1)
			return getString(R.string.top_links_shared_by_one, sharerDisplayName(sharers.get(0)));
		if(sharers.size()==2)
			return getString(R.string.top_links_shared_by_two, sharerDisplayName(sharers.get(0)), sharerDisplayName(sharers.get(1)));
		return getString(R.string.top_links_shared_by_many, sharerDisplayName(sharers.get(0)), sharerDisplayName(sharers.get(1)), sharers.size()-2);
	}

	static String sharerDisplayName(Account account){
		if(account==null)
			return "";
		if(!TextUtils.isEmpty(account.displayName)){
			String cleaned=account.displayName.replaceAll(":([a-zA-Z0-9_]+):", "").replaceAll("\\s+", " ").trim();
			if(!cleaned.isEmpty())
				return cleaned;
		}
		return account.username!=null ? account.username : "";
	}

	private void addTrailingRow(TopLinksGrouping.Result result){
		int shown=shownLinkCount(result);
		if(fillRunning || extensionRunning){
			displayItems.add(new CatchUpProgressStatusDisplayItem(
					"toplinks_progress",
					this,
					getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.PROGRESS,
					getString(R.string.top_links_loading_older),
					null,
					null));
		}else if(pendingRetry!=null){
			displayItems.add(new CatchUpProgressStatusDisplayItem(
					"toplinks_progress",
					this,
					getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.ERROR,
					errorText(),
					getString(R.string.try_again),
					pendingRetry));
		}else if(shown>0){
			displayItems.add(new CatchUpFooterStatusDisplayItem(
					"toplinks_footer",
					this,
					getActivity(),
					footerTitle(),
					footerBody(shown),
					getString(R.string.top_links_load_older),
					fill.serverEnded ? null : this::loadOlderPosts));
		}
	}

	private String footerTitle(){
		if(fill.end==CatchUpFill.End.CAP && !extended)
			return getString(R.string.top_links_footer_title_cap, activeMaxPosts);
		return getString(R.string.top_links_footer_title_done);
	}

	private String footerBody(int shownLinkCount){
		int postCount=data.size();
		if(extended)
			return getResources().getQuantityString(R.plurals.top_links_footer_body_extended, shownLinkCount, shownLinkCount, postCount);
		if(fill.end==CatchUpFill.End.CAP)
			return getResources().getQuantityString(R.plurals.top_links_footer_body_cap, shownLinkCount, shownLinkCount, postCount);
		return getResources().getQuantityString(R.plurals.top_links_footer_body_window_hours, shownLinkCount, shownLinkCount, postCount, activeWindowHours);
	}

	@Override
	protected void updateScopeAndSummary(){
		if(scopeLine==null || summaryLine==null)
			return;
		if(extended){
			scopeLine.setText(R.string.top_links_scope_extended);
		}else if(fill.capTruncated){
			scopeLine.setText(getString(R.string.top_links_scope_cap_hours, data.size(), activeWindowHours));
		}else{
			scopeLine.setText(getString(R.string.top_links_scope_hours, activeWindowHours));
		}

		if(fillRunning && lastResult==null){
			CatchUpFill.FillProgress progress=CatchUpFill.progress(fill, activeRequestCeiling);
			if(progress.pagesFetched>0){
				summaryLine.setText(getResources().getQuantityString(
						R.plurals.top_links_fetching_progress,
						progress.postsScanned,
						progress.postsScanned,
						progress.pagesFetched,
						progress.maxPages));
			}else{
				summaryLine.setText(getString(R.string.top_links_summary_scanning_hours, activeWindowHours));
			}
		}else if(lastResult!=null){
			int posts=data.size();
			String base;
			if(isHidingSingleSharerLinks()){
				int multi=lastResult.multiSharedCount;
				base=getResources().getQuantityString(R.plurals.top_links_summary_multi_only, multi, multi, posts);
			}else if(lastResult.multiSharedCount>0){
				int links=lastResult.totalLinkCount;
				base=getResources().getQuantityString(R.plurals.top_links_summary_links_multi, links, links, posts, lastResult.multiSharedCount);
			}else{
				int links=lastResult.totalLinkCount;
				base=getResources().getQuantityString(R.plurals.top_links_summary_links, links, links, posts);
			}
			if(!activeIncludeBoosts)
				base+=getString(R.string.top_links_summary_no_boosts_suffix);
			summaryLine.setText(base);
		}else{
			summaryLine.setText(getString(R.string.top_links_summary_scanning_hours, activeWindowHours));
		}
	}

	private void updateEmptyView(TopLinksGrouping.Result result){
		int shownLinks=shownLinkCount(result);
		if(shownLinks>0 || fillRunning || extensionRunning || pendingRetry!=null){
			emptyPrimaryAction=null;
			return;
		}
		boolean multiFilteredOut=!data.isEmpty() && isHidingSingleSharerLinks() && result!=null && !result.singleShared.isEmpty();
		boolean noLinksInPosts=!data.isEmpty() && !multiFilteredOut;
		boolean emptyWindow=data.isEmpty() && fill.end!=CatchUpFill.End.NONE;

		if(multiFilteredOut){
			int singleCount=result.singleShared.size();
			setEmptyText(extended
					? getString(R.string.top_links_empty_multi_only_extended)
					: getString(R.string.top_links_empty_multi_only_hours, activeWindowHours));
			if(emptySubtitle!=null){
				emptySubtitle.setVisibility(View.VISIBLE);
				emptySubtitle.setText(getResources().getQuantityString(R.plurals.top_links_empty_multi_only_sub, singleCount, singleCount, data.size()));
			}
			setEmptyButtonText(getResources().getQuantityString(R.plurals.top_links_show_all_single, singleCount, singleCount));
			setEmptyButtonVisible(true);
			emptyPrimaryAction=()->{
				showSingleSharedOverride=true;
				buildList();
			};
			if(emptySecondaryButton!=null)
				emptySecondaryButton.setVisibility(!fill.serverEnded ? View.VISIBLE : View.GONE);
		}else if(noLinksInPosts){
			setEmptyText(R.string.top_links_empty_posts);
			if(emptySubtitle!=null){
				emptySubtitle.setVisibility(View.VISIBLE);
				int pluralRes=activeIncludeBoosts
						? R.plurals.top_links_empty_posts_sub
						: R.plurals.top_links_empty_posts_no_boosts_sub;
				emptySubtitle.setText(getResources().getQuantityString(pluralRes, data.size(), data.size()));
			}
			if(!fill.serverEnded){
				setEmptyButtonText(R.string.top_links_load_older);
				setEmptyButtonVisible(true);
				emptyPrimaryAction=this::loadOlderPosts;
			}else{
				setEmptyButtonVisible(false);
				emptyPrimaryAction=null;
			}
			if(emptySecondaryButton!=null)
				emptySecondaryButton.setVisibility(View.GONE);
		}else if(emptyWindow){
			setEmptyText(getString(R.string.top_links_empty_window_hours, activeWindowHours));
			if(emptySubtitle!=null)
				emptySubtitle.setVisibility(View.GONE);
			if(!fill.serverEnded){
				setEmptyButtonText(R.string.top_links_load_older);
				setEmptyButtonVisible(true);
				emptyPrimaryAction=this::loadOlderPosts;
			}else{
				setEmptyButtonVisible(false);
				emptyPrimaryAction=null;
			}
			if(emptySecondaryButton!=null)
				emptySecondaryButton.setVisibility(View.GONE);
		}else{
			emptyPrimaryAction=null;
		}
	}

	@Override
	protected void removeStatus(Status status){
		data.remove(status);
		preloadedData.remove(status);
		if(loaded && !fillRunning)
			buildList();
	}

	@Override
	protected void onStatusUpdated(Status status){
		boolean updated=false;
		for(int i=0;i<data.size();i++){
			Status s=data.get(i);
			if(s.reblog!=null && s.reblog.id.equals(status.id)){
				s.reblog=status.clone();
				updated=true;
			}else if(s.id.equals(status.id)){
				data.set(i, status);
				updated=true;
			}
		}
		for(int i=0;i<preloadedData.size();i++){
			Status s=preloadedData.get(i);
			if(s.reblog!=null && s.reblog.id.equals(status.id)){
				s.reblog=status.clone();
			}else if(s.id.equals(status.id)){
				preloadedData.set(i, status);
			}
		}
		if(updated && loaded && !fillRunning)
			buildList();
	}

	private class TopLinksEventListener extends EventListener{
		@Subscribe
		@Override
		public void onStatusCreated(StatusCreatedEvent ev){
			// Frozen digest snapshot — new posts do not insert under the user's finger.
		}

		@Subscribe
		@Override
		public void onStatusDeleted(StatusDeletedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			boolean changed=false;
			for(int i=data.size()-1;i>=0;i--){
				Status s=data.get(i);
				if(ev.id.equals(s.id) || (s.reblog!=null && ev.id.equals(s.reblog.id))){
					data.remove(i);
					changed=true;
				}
			}
			preloadedData.removeIf(s->ev.id.equals(s.id) || (s.reblog!=null && ev.id.equals(s.reblog.id)));
			if(changed && loaded && !fillRunning)
				buildList();
		}

		@Subscribe
		@Override
		public void onPollUpdated(PollUpdatedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			boolean changed=false;
			for(Status status:data){
				Status contentStatus=status.getContentStatus();
				if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id)){
					contentStatus.poll=ev.poll;
					changed=true;
				}
			}
			for(Status status:preloadedData){
				Status contentStatus=status.getContentStatus();
				if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id)){
					contentStatus.poll=ev.poll;
				}
			}
			if(changed && loaded && !fillRunning)
				buildList();
		}

		@Subscribe
		@Override
		public void onRemoveAccountPostsEvent(RemoveAccountPostsEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			if(ev.isUnfollow && !shouldRemoveAccountPostsWhenUnfollowing())
				return;
			boolean changed=data.removeIf(s->s.account.id.equals(ev.postsByAccountID)
					|| (!ev.isUnfollow && s.reblog!=null && s.reblog.account.id.equals(ev.postsByAccountID)));
			preloadedData.removeIf(s->s.account.id.equals(ev.postsByAccountID)
					|| (!ev.isUnfollow && s.reblog!=null && s.reblog.account.id.equals(ev.postsByAccountID)));
			if(changed && loaded && !fillRunning)
				buildList();
		}

		@Subscribe
		@Override
		public void onStatusDisplaySettingsChanged(StatusDisplaySettingsChangedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			if(!loaded || fillRunning)
				return;
			updateScopeAndSummary();
			buildList();
		}
	}
}
