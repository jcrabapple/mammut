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
import org.joinmastodon.android.model.Poll;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.TopLinksGrouping;
import org.joinmastodon.android.ui.displayitems.CatchUpFooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.CatchUpProgressStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.FooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.LinkCardStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.MediaGridStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.PollFooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.PollOptionStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.SpoilerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkDividerStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkExpandStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TopLinkSectionHeaderStatusDisplayItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import androidx.annotation.Nullable;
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
	private final TopLinksGrouping.LinkExtractionCache linkCache=new TopLinksGrouping.LinkExtractionCache();
	private final ArrayList<Integer> cardGroups=new ArrayList<>();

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
			boolean includeBoostsChanged=newIncludeBoosts!=activeIncludeBoosts;
			activeIncludeBoosts=newIncludeBoosts;
			if(newMultiOnly!=activeMultiSharerOnly){
				activeMultiSharerOnly=newMultiOnly;
				showSingleSharedOverride=false;
			}
			if(loaded && !fillRunning){
				if(includeBoostsChanged){
					buildList();
				}else{
					rebuildDisplayItems();
				}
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
		linkCache.clear();
		cardGroups.clear();
		if(cardDecoration!=null)
			cardDecoration.setGroups(new int[0]);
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
		lastResult=TopLinksGrouping.group(data, activeIncludeBoosts, linkCache);
		rebuildDisplayItems();
	}

	private void rebuildDisplayItems(){
		if(getActivity()==null)
			return;
		if(lastResult==null)
			lastResult=TopLinksGrouping.group(data, activeIncludeBoosts, linkCache);
		TopLinksGrouping.Result result=lastResult;
		displayItems.clear();
		cardGroups.clear();
		updateScopeAndSummary();

		boolean hideSingle=isHidingSingleSharerLinks();
		loadRelationshipsForStatuses(collectVisiblePosts(result, hideSingle));
		boolean hasMulti=!result.multiShared.isEmpty();
		boolean hasVisibleSingle=!hideSingle && !result.singleShared.isEmpty();
		boolean hasVisibleLinks=hasMulti || hasVisibleSingle;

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
					cardGroups.add(-1);
				}
				for(TopLinksGrouping.LinkGroup g:result.multiShared){
					addLinkGroupCard(g, groupIndex++, displayItems, cardGroups);
				}
			}

			if(hasVisibleSingle){
				if(hasMulti){
					displayItems.add(buildSingleSharedSectionHeader(result.singleShared.size()));
					cardGroups.add(-1);
				}
				if(!hasMulti || !singleSharedCollapsed){
					for(TopLinksGrouping.LinkGroup g:result.singleShared){
						addLinkGroupCard(g, groupIndex++, displayItems, cardGroups);
					}
				}
			}
			StatusDisplayItem trailing=buildTrailingRow(result);
			if(trailing!=null){
				displayItems.add(trailing);
				cardGroups.add(-1);
			}
		}else if(pendingRetry!=null || extensionRunning){
			StatusDisplayItem trailing=buildTrailingRow(result);
			if(trailing!=null){
				displayItems.add(trailing);
				cardGroups.add(-1);
			}
		}

		populateNestedQuotes(displayItems);
		syncCardDecoration();
		adapter.notifyDataSetChanged();
		updateEmptyView(result);
	}

	static List<Status> collectVisiblePosts(@Nullable TopLinksGrouping.Result result, boolean hideSingleSharerLinks){
		if(result==null)
			return Collections.emptyList();
		ArrayList<Status> posts=new ArrayList<>();
		for(TopLinksGrouping.LinkGroup g:result.multiShared){
			posts.addAll(g.posts);
		}
		if(!hideSingleSharerLinks){
			for(TopLinksGrouping.LinkGroup g:result.singleShared){
				posts.addAll(g.posts);
			}
		}
		return posts;
	}

	private void syncCardDecoration(){
		if(cardDecoration==null)
			return;
		int[] groups=new int[cardGroups.size()];
		for(int i=0;i<groups.length;i++)
			groups[i]=cardGroups.get(i);
		cardDecoration.setGroups(groups);
	}

	private TopLinkSectionHeaderStatusDisplayItem buildSingleSharedSectionHeader(int singleSharedCount){
		String singleCount=getResources().getQuantityString(R.plurals.top_links_count, singleSharedCount, singleSharedCount);
		return new TopLinkSectionHeaderStatusDisplayItem(
				"toplinks_section_more",
				this,
				getActivity(),
				getString(R.string.top_links_section_more),
				singleCount,
				true,
				singleSharedCollapsed,
				this::toggleSingleSharedSection);
	}

	private void toggleSingleSharedSection(){
		if(getActivity()==null || lastResult==null)
			return;
		int headerIndex=-1;
		for(int i=0;i<displayItems.size();i++){
			StatusDisplayItem item=displayItems.get(i);
			if(item instanceof TopLinkSectionHeaderStatusDisplayItem && "toplinks_section_more".equals(item.parentID)){
				headerIndex=i;
				break;
			}
		}
		if(headerIndex==-1){
			rebuildDisplayItems();
			return;
		}
		singleSharedCollapsed=!singleSharedCollapsed;
		displayItems.set(headerIndex, buildSingleSharedSectionHeader(lastResult.singleShared.size()));

		int sectionStart=headerIndex+1;
		int sectionEnd=(!displayItems.isEmpty() && isTrailingRow(displayItems.get(displayItems.size()-1)))
				? displayItems.size()-1
				: displayItems.size();

		if(singleSharedCollapsed){
			int removeCount=sectionEnd-sectionStart;
			if(removeCount>0){
				displayItems.subList(sectionStart, sectionEnd).clear();
				cardGroups.subList(sectionStart, sectionEnd).clear();
			}
			syncCardDecoration();
			adapter.notifyItemChanged(headerIndex);
			if(removeCount>0)
				adapter.notifyItemRangeRemoved(sectionStart, removeCount);
		}else{
			ArrayList<StatusDisplayItem> newItems=new ArrayList<>();
			ArrayList<Integer> newGroups=new ArrayList<>();
			int groupIndex=lastResult.multiShared.size();
			for(TopLinksGrouping.LinkGroup g:lastResult.singleShared){
				addLinkGroupCard(g, groupIndex++, newItems, newGroups);
			}
			if(!newItems.isEmpty()){
				populateNestedQuotes(newItems);
				displayItems.addAll(sectionStart, newItems);
				cardGroups.addAll(sectionStart, newGroups);
			}
			syncCardDecoration();
			adapter.notifyItemChanged(headerIndex);
			if(!newItems.isEmpty())
				adapter.notifyItemRangeInserted(sectionStart, newItems.size());
		}
	}

	private void toggleLinkGroupExpanded(TopLinksGrouping.LinkGroup g){
		if(getActivity()==null)
			return;
		String expandParentId="toplink_expand_"+g.canonicalKey;
		int expandIndex=-1;
		for(int i=0;i<displayItems.size();i++){
			StatusDisplayItem item=displayItems.get(i);
			if(item instanceof TopLinkExpandStatusDisplayItem && expandParentId.equals(item.parentID)){
				expandIndex=i;
				break;
			}
		}
		if(expandIndex==-1){
			rebuildDisplayItems();
			return;
		}
		int cardId=cardGroups.get(expandIndex);
		boolean nowExpanded;
		if(expandedLinkKeys.contains(g.canonicalKey)){
			expandedLinkKeys.remove(g.canonicalKey);
			nowExpanded=false;
		}else{
			expandedLinkKeys.add(g.canonicalKey);
			nowExpanded=true;
		}

		if(nowExpanded){
			ArrayList<StatusDisplayItem> extraItems=new ArrayList<>();
			for(int i=INITIAL_COMMENTS_PER_CARD;i<g.posts.size();i++){
				extraItems.add(new TopLinkDividerStatusDisplayItem(
						"toplink_div_"+g.canonicalKey+"_"+i,
						this,
						getActivity()));
				extraItems.addAll(buildCardPostDisplayItems(g.posts.get(i)));
			}
			ArrayList<Integer> extraGroups=new ArrayList<>(extraItems.size());
			for(int k=0;k<extraItems.size();k++)
				extraGroups.add(cardId);
			if(!extraItems.isEmpty()){
				populateNestedQuotes(extraItems);
				displayItems.addAll(expandIndex, extraItems);
				cardGroups.addAll(expandIndex, extraGroups);
			}
			int newExpandIndex=expandIndex+extraItems.size();
			displayItems.set(newExpandIndex, buildExpandItem(g, true));
			syncCardDecoration();
			if(!extraItems.isEmpty())
				adapter.notifyItemRangeInserted(expandIndex, extraItems.size());
			adapter.notifyItemChanged(newExpandIndex);
		}else{
			String firstExtraDividerId="toplink_div_"+g.canonicalKey+"_"+INITIAL_COMMENTS_PER_CARD;
			int removeStart=-1;
			for(int i=expandIndex-1;i>=0 && cardGroups.get(i)==cardId;i--){
				if(firstExtraDividerId.equals(displayItems.get(i).parentID)){
					removeStart=i;
					break;
				}
			}
			if(removeStart==-1){
				rebuildDisplayItems();
				return;
			}
			int removeCount=expandIndex-removeStart;
			if(removeCount>0){
				displayItems.subList(removeStart, expandIndex).clear();
				cardGroups.subList(removeStart, expandIndex).clear();
			}
			displayItems.set(removeStart, buildExpandItem(g, false));
			syncCardDecoration();
			if(removeCount>0)
				adapter.notifyItemRangeRemoved(removeStart, removeCount);
			adapter.notifyItemChanged(removeStart);
		}
	}

	private TopLinkExpandStatusDisplayItem buildExpandItem(TopLinksGrouping.LinkGroup g, boolean expanded){
		int hiddenCount=g.posts.size()-INITIAL_COMMENTS_PER_CARD;
		String toggleLabel=expanded
				? getString(R.string.top_links_show_fewer)
				: getResources().getQuantityString(R.plurals.top_links_show_more, hiddenCount, hiddenCount);
		return new TopLinkExpandStatusDisplayItem(
				"toplink_expand_"+g.canonicalKey,
				this,
				getActivity(),
				toggleLabel,
				expanded,
				()->toggleLinkGroupExpanded(g));
	}

	private List<StatusDisplayItem> buildCardPostDisplayItems(Status s){
		Status current=getStatusByID(s.id);
		if(current!=null)
			s=current;
		List<StatusDisplayItem> postItems=buildDisplayItems(s, StatusDisplayItem.FLAG_NO_LINK_CARD | StatusDisplayItem.FLAG_FULL_WIDTH);
		for(StatusDisplayItem di:postItems){
			adjustCardItemInsets(di);
		}
		return postItems;
	}

	private void addLinkGroupCard(TopLinksGrouping.LinkGroup g, int cardId, List<StatusDisplayItem> targetItems, List<Integer> targetCardGroups){
		int sharerCount=g.getUniqueSharerCount();
		String summaryText=formatSharerSummary(g.sharers);
		String pillText=sharerCount>=2
				? getResources().getQuantityString(R.plurals.top_links_sharer_count, sharerCount, sharerCount)
				: null;

		targetItems.add(new TopLinkHeaderStatusDisplayItem(
				"toplink_header_"+g.canonicalKey,
				this,
				getActivity(),
				g.sharers,
				summaryText,
				sharerCount,
				pillText));
		targetCardGroups.add(cardId);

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
		targetItems.add(heroCard);
		targetCardGroups.add(cardId);

		boolean expanded=expandedLinkKeys.contains(g.canonicalKey);
		int visiblePosts=expanded ? g.posts.size() : Math.min(INITIAL_COMMENTS_PER_CARD, g.posts.size());
		for(int i=0;i<visiblePosts;i++){
			if(i>0){
				targetItems.add(new TopLinkDividerStatusDisplayItem(
						"toplink_div_"+g.canonicalKey+"_"+i,
						this,
						getActivity()));
				targetCardGroups.add(cardId);
			}
			List<StatusDisplayItem> postItems=buildCardPostDisplayItems(g.posts.get(i));
			targetItems.addAll(postItems);
			for(int k=0;k<postItems.size();k++)
				targetCardGroups.add(cardId);
		}

		if(g.posts.size()>INITIAL_COMMENTS_PER_CARD){
			targetItems.add(buildExpandItem(g, expanded));
			targetCardGroups.add(cardId);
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

	private static boolean isTrailingRow(StatusDisplayItem item){
		return (item instanceof CatchUpFooterStatusDisplayItem && "toplinks_footer".equals(item.parentID))
				|| (item instanceof CatchUpProgressStatusDisplayItem && "toplinks_progress".equals(item.parentID));
	}

	@Nullable
	private StatusDisplayItem buildTrailingRow(@Nullable TopLinksGrouping.Result result){
		int shown=shownLinkCount(result);
		if(fillRunning || extensionRunning){
			return new CatchUpProgressStatusDisplayItem(
					"toplinks_progress",
					this,
					getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.PROGRESS,
					getString(R.string.top_links_loading_older),
					null,
					null);
		}else if(pendingRetry!=null){
			return new CatchUpProgressStatusDisplayItem(
					"toplinks_progress",
					this,
					getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.ERROR,
					errorText(),
					getString(R.string.try_again),
					pendingRetry);
		}else if(shown>0){
			return new CatchUpFooterStatusDisplayItem(
					"toplinks_footer",
					this,
					getActivity(),
					footerTitle(),
					footerBody(shown),
					getString(R.string.top_links_load_older),
					fill.serverEnded ? null : this::loadOlderPosts);
		}
		return null;
	}

	@Override
	protected void updateTrailingRow(){
		if(getActivity()==null)
			return;
		boolean hasTrailing=!displayItems.isEmpty() && isTrailingRow(displayItems.get(displayItems.size()-1));
		StatusDisplayItem newTrailing=buildTrailingRow(lastResult);
		if(hasTrailing && newTrailing!=null){
			int lastIndex=displayItems.size()-1;
			displayItems.set(lastIndex, newTrailing);
			adapter.notifyItemChanged(lastIndex);
		}else if(!hasTrailing && newTrailing!=null){
			int insertIndex=displayItems.size();
			displayItems.add(newTrailing);
			cardGroups.add(-1);
			syncCardDecoration();
			adapter.notifyItemInserted(insertIndex);
		}else if(hasTrailing){
			int lastIndex=displayItems.size()-1;
			displayItems.remove(lastIndex);
			cardGroups.remove(lastIndex);
			syncCardDecoration();
			adapter.notifyItemRemoved(lastIndex);
		}
		updateEmptyView(lastResult);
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
				rebuildDisplayItems();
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
		linkCache.evict(status);
		data.remove(status);
		preloadedData.remove(status);
		if(loaded && !fillRunning)
			buildList();
	}

	@Override
	protected void onStatusUpdated(Status status){
		ArrayList<Status> updatedStatuses=new ArrayList<>();
		boolean linksChanged=false;
		for(int i=0;i<data.size();i++){
			Status s=data.get(i);
			if(s.reblog!=null && s.reblog.id.equals(status.id)){
				List<TopLinksGrouping.ExtractedLink> oldLinks=activeIncludeBoosts
						? TopLinksGrouping.extractLinks(s, linkCache)
						: null;
				s.reblog=status.clone();
				if(activeIncludeBoosts){
					List<TopLinksGrouping.ExtractedLink> newLinks=TopLinksGrouping.extractLinks(s, linkCache);
					if(!TopLinksGrouping.areExtractedLinksEquivalent(oldLinks, newLinks))
						linksChanged=true;
				}
				updatedStatuses.add(s);
			}else if(s.id.equals(status.id)){
				List<TopLinksGrouping.ExtractedLink> oldLinks=TopLinksGrouping.extractLinks(s, linkCache);
				data.set(i, status);
				List<TopLinksGrouping.ExtractedLink> newLinks=TopLinksGrouping.extractLinks(status, linkCache);
				if(!TopLinksGrouping.areExtractedLinksEquivalent(oldLinks, newLinks))
					linksChanged=true;
				updatedStatuses.add(status);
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
		if(updatedStatuses.isEmpty() || !loaded || fillRunning)
			return;
		if(linksChanged || lastResult==null){
			buildList();
			return;
		}
		if(getActivity()==null)
			return;
		ArrayList<StatusDisplayItem> replacedItems=new ArrayList<>();
		for(Status s:updatedStatuses){
			updateStatusDisplayItemsInPlace(s, replacedItems);
		}
		if(!replacedItems.isEmpty())
			populateNestedQuotes(replacedItems);
	}

	private void updateStatusDisplayItemsInPlace(Status s, List<StatusDisplayItem> replacedItems){
		int i=0;
		while(i<displayItems.size()){
			if(s.id.equals(displayItems.get(i).parentID)){
				int start=i;
				while(i<displayItems.size() && s.id.equals(displayItems.get(i).parentID)){
					i++;
				}
				int oldSize=i-start;
				int cardId=cardGroups.get(start);
				List<StatusDisplayItem> newPostItems=buildCardPostDisplayItems(s);
				replacedItems.addAll(newPostItems);
				int newSize=newPostItems.size();

				List<StatusDisplayItem> subList=displayItems.subList(start, i);
				subList.clear();
				subList.addAll(newPostItems);

				if(oldSize!=newSize){
					List<Integer> groupSubList=cardGroups.subList(start, i);
					groupSubList.clear();
					for(int k=0;k<newSize;k++)
						groupSubList.add(cardId);
					syncCardDecoration();
				}

				if(oldSize==newSize){
					adapter.notifyItemRangeChanged(start, newSize);
				}else if(oldSize<newSize){
					adapter.notifyItemRangeChanged(start, oldSize);
					adapter.notifyItemRangeInserted(start+oldSize, newSize-oldSize);
				}else{
					adapter.notifyItemRangeChanged(start, newSize);
					adapter.notifyItemRangeRemoved(start+newSize, oldSize-newSize);
				}
				i=start+newSize;
			}else{
				i++;
			}
		}
	}

	@Override
	protected void updatePoll(String itemID, Status status, Poll poll){
		if(status.poll!=poll)
			status.poll=poll;
		if(getActivity()==null)
			return;
		int i=0;
		while(i<displayItems.size()){
			if(itemID.equals(displayItems.get(i).parentID) && displayItems.get(i) instanceof PollOptionStatusDisplayItem){
				int firstOptionIndex=i;
				int footerIndex=-1;
				for(int j=i;j<displayItems.size();j++){
					StatusDisplayItem item=displayItems.get(j);
					if(!itemID.equals(item.parentID))
						break;
					if(item instanceof PollFooterStatusDisplayItem){
						footerIndex=j;
						break;
					}
				}
				if(footerIndex==-1){
					i++;
					continue;
				}
				int prevSize=footerIndex-firstOptionIndex+1;
				int cardId=cardGroups.get(firstOptionIndex);
				List<StatusDisplayItem> pollItems=displayItems.subList(firstOptionIndex, footerIndex+1);
				pollItems.clear();
				StatusDisplayItem.buildPollItems(itemID, this, getActivity(), poll, status, pollItems);
				int newSize=pollItems.size();
				if(prevSize!=newSize){
					List<Integer> groupSubList=cardGroups.subList(firstOptionIndex, firstOptionIndex+prevSize);
					groupSubList.clear();
					for(int k=0;k<newSize;k++)
						groupSubList.add(cardId);
					syncCardDecoration();
					adapter.notifyItemRangeRemoved(firstOptionIndex, prevSize);
					adapter.notifyItemRangeInserted(firstOptionIndex, newSize);
				}else{
					adapter.notifyItemRangeChanged(firstOptionIndex, newSize);
				}
				i=firstOptionIndex+newSize;
			}else{
				i++;
			}
		}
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
					linkCache.evict(s);
					data.remove(i);
					changed=true;
				}
			}
			linkCache.evict(ev.id);
			preloadedData.removeIf(s->ev.id.equals(s.id) || (s.reblog!=null && ev.id.equals(s.reblog.id)));
			if(changed && loaded && !fillRunning)
				buildList();
		}

		@Subscribe
		@Override
		public void onPollUpdated(PollUpdatedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			for(Status status:data){
				Status contentStatus=status.getContentStatus();
				if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id)){
					if(loaded && !fillRunning){
						updatePoll(status.id, contentStatus, ev.poll);
					}else{
						contentStatus.poll=ev.poll;
					}
				}
			}
			for(Status status:preloadedData){
				Status contentStatus=status.getContentStatus();
				if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id)){
					contentStatus.poll=ev.poll;
				}
			}
		}

		@Subscribe
		@Override
		public void onRemoveAccountPostsEvent(RemoveAccountPostsEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			if(ev.isUnfollow && !shouldRemoveAccountPostsWhenUnfollowing())
				return;
			boolean changed=false;
			for(int i=data.size()-1;i>=0;i--){
				Status s=data.get(i);
				if(s.account.id.equals(ev.postsByAccountID)
						|| (!ev.isUnfollow && s.reblog!=null && s.reblog.account.id.equals(ev.postsByAccountID))){
					linkCache.evict(s);
					data.remove(i);
					changed=true;
				}
			}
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
			rebuildDisplayItems();
		}
	}
}
