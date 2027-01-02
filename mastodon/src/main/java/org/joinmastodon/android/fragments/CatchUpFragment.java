package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.session.AccountLocalPreferences;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.StatusCreatedEvent;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.CatchUpGrouping;
import org.joinmastodon.android.ui.displayitems.CatchUpFooterStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.CatchUpHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.CatchUpProgressStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.text.HtmlParser;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * MAMMUT: Catch up — the bounded reading view specified in docs/CATCH-UP-SPEC.md.
 *
 * A snapshot fetch of the home timeline over a fixed 24-hour window (or a 200-post
 * cap, whichever comes first), rendered once as author groups with the boosts in a
 * separate collapsible section, and an honest end footer. It is not a mode of Home
 * and never inserts fresh posts under the reader's finger: opening the screen is
 * the only way to refresh it, and leaving it cancels whatever is in flight.
 *
 * Fetch-first/display-once (spec §3): the sequential backward fill runs to the
 * window/cap regardless of filters; the current tab's view filters then project
 * the raw set into display items. Filters therefore never add a request, and the
 * request ceiling is exactly 5 (5 pages x 40 posts = the 200 cap) in the worst
 * case, plus one user-initiated request per "Load older posts" tap after that.
 */
public class CatchUpFragment extends HomeSnapshotFillFragment{
	public static final long CATCH_UP_WINDOW_MS=24L*60*60*1000; // 24 hours, epoch-elapsed
	public static final int CATCH_UP_MAX_POSTS=200;
	private static final int REQUEST_CEILING=5; // 5 x 40 = 200 = CATCH_UP_MAX_POSTS by construction
	private static final String STATE_WINDOW_START="catchUpWindowStart";
	private static final String STATE_FILL_STARTED_AT="catchUpFillStartedAt";
	private static final String STATE_HAS_PREVIOUS_CATCH_UP="catchUpHasPreviousCatchUp";
	private static final String STATE_MARKER_COMMITTED="catchUpMarkerCommitted";
	private static final java.time.format.DateTimeFormatter SINCE_FORMATTER=
			java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT);

	/** Start of the window this catch-up covers, in epoch millis. */
	private long windowStart;
	/** When this catch-up began; stored on completion so the next one starts there. */
	private long fillStartedAt;
	/** True when a previous catch-up exists, which changes what the scope line may claim. */
	private boolean hasPreviousCatchUp;
	/** True once this session has persisted fillStartedAt to catchUpLastAt. */
	private boolean markerCommitted;
	/** How many of the fetched statuses are actually rendered: posts, not boosts or replies. */
	private int shownCount;

	private boolean boostsCollapsed; // session-only, by design (spec §5)

	private TextView scopeLine, filterSummary;
	private TextView emptySubtitle;
	private Button emptySecondaryButton;

	public CatchUpFragment(){
		setLayout(R.layout.fragment_catch_up);
		setListLayoutId(R.layout.fragment_catch_up_list);
		// MAMMUT: Catch up is a frozen snapshot (spec §3): the event listener ignores
		// status-created events entirely, but still honors deletions, edits and the
		// display-settings event that fires when the tab's view filters change.
		// Initialize once in the constructor so configuration changes on a retained
		// fragment never replace the Otto-registered listener in onAttach().
		eventListener=new CatchUpEventListener();
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		setTitle(R.string.catch_up);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		scopeLine=view.findViewById(R.id.catch_up_scope);
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P)
			scopeLine.setAccessibilityHeading(true); // spec §8: the screen's first heading
		filterSummary=view.findViewById(R.id.catch_up_filters);
		loadingStatus=view.findViewById(R.id.catch_up_loading_status);
		loadingProgress=view.findViewById(R.id.catch_up_loading_progress);
		// Catch up has no view settings of its own: what it shows is the point of it.
		// The custom empty view carries a supporting line and a secondary action on
		// top of the appkit empty_text/empty_button pair (spec §7 filtered-to-empty).
		if(emptyView!=null){
			emptySubtitle=emptyView.findViewById(R.id.empty_subtitle);
			emptySecondaryButton=emptyView.findViewById(R.id.empty_button_secondary);
			// The label must be set here: the button is only made visible in the
			// filtered-to-empty state, and showing it without text produced a blank bar.
			emptySecondaryButton.setText(R.string.catch_up_load_older);
			emptySecondaryButton.setOnClickListener(v->loadOlderPosts());
		}
		if(savedInstanceState!=null){
			windowStart=savedInstanceState.getLong(STATE_WINDOW_START, windowStart);
			fillStartedAt=savedInstanceState.getLong(STATE_FILL_STARTED_AT, fillStartedAt);
			hasPreviousCatchUp=savedInstanceState.getBoolean(STATE_HAS_PREVIOUS_CATCH_UP, hasPreviousCatchUp);
			markerCommitted=savedInstanceState.getBoolean(STATE_MARKER_COMMITTED, markerCommitted);
		}
		updateScopeAndSummary();
		// Each time the view is created — first open and every configuration change —
		// the snapshot is refetched (spec §3: refetching is cheaper than retaining a
		// cursor-sensitive snapshot). startFill() cancels anything still in flight.
		startFill();
	}

	@Override
	public void onSaveInstanceState(Bundle outState){
		super.onSaveInstanceState(outState);
		outState.putLong(STATE_WINDOW_START, windowStart);
		outState.putLong(STATE_FILL_STARTED_AT, fillStartedAt);
		outState.putBoolean(STATE_HAS_PREVIOUS_CATCH_UP, hasPreviousCatchUp);
		outState.putBoolean(STATE_MARKER_COMMITTED, markerCommitted);
	}

// Fill hooks (spec §2-§3)

	@Override
	protected void onResetBeforeFill(){
		boostsCollapsed=false;
	}

	@Override
	protected long computeFillCutoff(long now){
		long lastAt=AccountSessionManager.get(accountID).getLocalPreferences().catchUpLastAt;
		// The window starts where the last completed catch-up started. A first run, or a
		// return after more than a day, falls back to 24 hours: a catch-up is a day's
		// reading, not an archive dig. R4 F9: a marker from the future (clock skew) is
		// rejected and falls back to the same 24h floor. Across configuration changes or
		// view recreations in the same session, reuse the already-initialized window
		// instead of reading the newly committed catchUpLastAt.
		CatchUpFill.SessionWindow window=CatchUpFill.resolveSessionWindow(
				now, lastAt, CATCH_UP_WINDOW_MS,
				windowStart, fillStartedAt, hasPreviousCatchUp, markerCommitted);
		windowStart=window.windowStart;
		fillStartedAt=window.fillStartedAt;
		hasPreviousCatchUp=window.hasPreviousCatchUp;
		markerCommitted=window.markerCommitted;
		return windowStart;
	}

	@Override
	protected int getMaxPosts(){
		return CATCH_UP_MAX_POSTS;
	}

	@Override
	protected int getRequestCeiling(){
		return REQUEST_CEILING;
	}

	@Override
	protected void onFillCompleted(){
		// Only a completed, non-cap-truncated fill advances the marker: abandoning the
		// view mid-fetch, erroring out, or stopping at the cap must never skip posts the
		// reader never saw (R4 F5 — a CAP-truncated window keeps the old marker, so the
		// remainder is still inside the next catch-up's window). Commit at most once per
		// session using the original fillStartedAt.
		if(pendingRetry==null && CatchUpFill.shouldCommitMarker(fill, markerCommitted, fillStartedAt)){
			AccountLocalPreferences lp=AccountSessionManager.get(accountID).getLocalPreferences();
			lp.catchUpLastAt=fillStartedAt;
			lp.save();
			markerCommitted=true;
		}
	}

	@Override
	protected int getFetchingStringRes(){
		return R.string.catch_up_fetching;
	}

	@Override
	protected int getFetchingProgressPluralsRes(){
		return R.plurals.catch_up_fetching_progress;
	}

	@Override
	protected int getErrorHintRes(){
		return R.string.catch_up_error_unchanged;
	}

// List construction (spec §4-§6)

	@Override
	protected boolean shouldShowStatus(Status s){
		// Catch up reads posts. Boosts and replies are not part of that reading, and the
		// view offers no control that could ask for them.
		return isCatchUpStatusVisible(s);
	}

	static boolean isCatchUpStatusVisible(Status s){
		return s!=null && s.reblog==null && s.inReplyToId==null;
	}

	static List<Status> filterStatusesForCatchUp(Collection<Status> statuses){
		if(statuses==null || statuses.isEmpty())
			return Collections.emptyList();
		ArrayList<Status> filtered=new ArrayList<>();
		for(Status s:statuses){
			if(isCatchUpStatusVisible(s))
				filtered.add(s);
		}
		return filtered;
	}

	@Override
	protected void buildList(){
		if(getActivity()==null)
			return;
		displayItems.clear();
		ArrayList<Status> filtered=new ArrayList<>();
		for(Status s:data){
			if(shouldShowStatus(s))
				filtered.add(s);
		}
		loadRelationshipsForStatuses(filtered);
		// Card groups: one elevated card per author group (and one for the boosts
		// section). Negative means the row sits outside any card.
		ArrayList<Integer> cardOf=new ArrayList<>();
		shownCount=shownCountOf(data);
		if(!filtered.isEmpty()){
			CatchUpGrouping.Result grouping=CatchUpGrouping.group(filtered);
			int groupIndex=0;
			for(CatchUpGrouping.AuthorGroup g:grouping.authors){
				int cardId=groupIndex++;
				displayItems.add(new CatchUpHeaderStatusDisplayItem("catchup_author_"+g.account.id, this, getActivity(),
						authorDisplayName(g),
						getResources().getQuantityString(R.plurals.catch_up_card_posts, g.posts.size(), g.posts.size()),
						false, false, null, g.account));
				cardOf.add(cardId);
				for(Status s:g.posts){
					// A relative time is the wrong instrument in a bounded reading view: the
					// reader is inside a fixed 24 hours and needs the actual moment.
					cardOf.add(cardId);
					displayItems.add(new org.joinmastodon.android.ui.displayitems.CatchUpTimestampStatusDisplayItem("catchup_ts_"+s.id, this, getActivity(), s.createdAt));
					List<StatusDisplayItem> postItems=buildDisplayItems(s, StatusDisplayItem.FLAG_NO_HEADER);
					// MAMMUT: with no header row, a media-only post starts flush against the
					// divider above it. Give the first block a gap so it reads as a post.
					for(StatusDisplayItem di:postItems){
						if(di instanceof org.joinmastodon.android.ui.displayitems.MediaGridStatusDisplayItem mg){
							if(di==postItems.get(0)) mg.extraTopSpacingPx=me.grishka.appkit.utils.V.dp(8);
							// Catch up is an explicitly chosen reading mode: descriptions are part of
							// it, not a global preference the reader has to have found first.
							mg.forceInlineAlt=true;
							// The card supplies the outer margin, so media starts level with the
							// text instead of carrying the ordinary header-row inset.
							mg.leadingInsetPx=me.grishka.appkit.utils.V.dp(16);
						}else if(di instanceof org.joinmastodon.android.ui.displayitems.TextStatusDisplayItem t){
							// No avatar column exists inside a card, so the 48dp header inset would
							// leave the text floating in the middle of the card.
							t.leadingInsetPx=0;
						}else if(di instanceof org.joinmastodon.android.ui.displayitems.LinkCardStatusDisplayItem l){
							// Same 64dp avatar-column inset as text: there is no avatar column here.
							l.leadingInsetPx=me.grishka.appkit.utils.V.dp(16);
						}else if(di instanceof org.joinmastodon.android.ui.displayitems.FooterStatusDisplayItem f){
							// The action row keeps its own 8dp, landing it on the same 16dp line as text.
							f.leadingInsetPx=me.grishka.appkit.utils.V.dp(8);
						}else if(di instanceof org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem p){
							p.leadingInsetPx=me.grishka.appkit.utils.V.dp(16);
						}else if(di instanceof org.joinmastodon.android.ui.displayitems.SpoilerStatusDisplayItem sp){
							for(StatusDisplayItem sub:sp.contentItems){
								if(sub instanceof org.joinmastodon.android.ui.displayitems.FediScrobblePillStatusDisplayItem p)
									p.leadingInsetPx=me.grishka.appkit.utils.V.dp(16);
							}
						}
					}
					for(int i=0; i<postItems.size(); i++)
						cardOf.add(cardId);
					displayItems.addAll(postItems);
				}
			}
			populateNestedQuotes(displayItems);
			addTrailingRow();
		}else{
			// Filtered-to-empty has no end footer (spec §6): its state lives in the
			// empty view. The mid-fill / extension inline error row still applies.
			if(pendingRetry!=null)
				addTrailingRow();
		}
		// Anything added by the trailing row helpers sits outside every card.
		while(cardOf.size()<displayItems.size())
			cardOf.add(-1);
		int[] groups=new int[cardOf.size()];
		for(int i=0; i<groups.length; i++)
			groups[i]=cardOf.get(i);
		if(cardDecoration!=null)
			cardDecoration.setGroups(groups);
		adapter.notifyDataSetChanged();
		updateEmptyView(filtered.size());
	}

	private void addTrailingRow(){
		if(fillRunning || extensionRunning){
			displayItems.add(new CatchUpProgressStatusDisplayItem("catchup_progress", this, getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.PROGRESS, getString(R.string.catch_up_loading_older), null, null));
		}else if(pendingRetry!=null){
			displayItems.add(new CatchUpProgressStatusDisplayItem("catchup_progress", this, getActivity(),
					CatchUpProgressStatusDisplayItem.Mode.ERROR, errorText(), getString(R.string.try_again), pendingRetry));
		}else{
			displayItems.add(new CatchUpFooterStatusDisplayItem("catchup_footer", this, getActivity(),
					footerTitle(), footerBody(), getString(R.string.catch_up_load_older),
					fill.serverEnded ? null : this::loadOlderPosts));
		}
	}

	private CharSequence authorDisplayName(CatchUpGrouping.AuthorGroup g){
		String name=g.account.displayName;
		if(TextUtils.isEmpty(name))
			name=g.account.username;
		return g.account.emojis==null ? name : HtmlParser.parseCustomEmoji(name, g.account.emojis);
	}

	private String footerTitle(){
		if(fill.end==CatchUpFill.End.CAP)
			return getString(R.string.catch_up_footer_title_cap);
		return getString(R.string.catch_up_footer_title_done);
	}

	private String footerBody(){
		// Counts describe what is on screen. Fetched statuses that this view refuses to
		// show (boosts, replies) must not be counted as if the reader had seen them.
		// R4 F6: the footer states what Mammut fetched, never what "the server has" —
		// the only count it can vouch for is the fetched originals it shows.
		int n=shownCount;
		return switch(CatchUpFill.footerBody(extended, fill.end, hasPreviousCatchUp)){
			case CAP -> getResources().getQuantityString(R.plurals.catch_up_footer_body_cap, n, n);
			case EXTENDED -> getResources().getQuantityString(R.plurals.catch_up_footer_body_extended, n, n);
			case SINCE -> getResources().getQuantityString(R.plurals.catch_up_footer_body_since, n, n);
			case WINDOW -> getResources().getQuantityString(R.plurals.catch_up_footer_body_window, n, n);
		};
	}

	/** R4 F3: posts shown by this view — no boosts, no replies — counted from the list itself, never from a stale field. */
	static int shownCountOf(List<Status> statuses){
		int n=0;
		for(Status s:statuses){
			if(s.reblog==null && s.inReplyToId==null)
				n++;
		}
		return n;
	}



// Header and empty view (spec §4, §7)

	@Override
	protected void updateScopeAndSummary(){
		if(scopeLine==null)
			return;
		if(extended){
			// The window no longer applies once the user has left it; the scope line
			// must not keep claiming a span it is not showing (spec §6's no-overclaim rule).
			scopeLine.setText(R.string.catch_up_scope_extended);
		}else if(fill.capTruncated){
			// R4 F3: the count is derived from `data` at format time, not read from a
			// field buildList may not have refreshed yet — the moment the fill ends the
			// scope line names the real, nonzero count.
			scopeLine.setText(getString(R.string.catch_up_scope_cap, shownCountOf(data)));
		}else if(hasPreviousCatchUp){
			// An Instant carries no calendar fields, so the localized formatter needs a zone
			// before it can name a month. Without it this threw on the second open.
			scopeLine.setText(getString(R.string.catch_up_scope_since,
					SINCE_FORMATTER.withZone(java.time.ZoneId.systemDefault()).format(Instant.ofEpochMilli(windowStart))));
		}else{
			scopeLine.setText(R.string.catch_up_scope);
		}
		filterSummary.setText(R.string.catch_up_summary_posts_only);
	}

	private void updateEmptyView(int filteredCount){
		boolean filteredEmpty=!data.isEmpty() && filteredCount==0;
		boolean emptyWindow=data.isEmpty() && !fillRunning && fill.end!=CatchUpFill.End.NONE && pendingRetry==null;
		if(emptySubtitle!=null)
			emptySubtitle.setVisibility(filteredEmpty ? View.VISIBLE : View.GONE);
		// R4 F10: with the server ended, "Load older posts" can never return anything;
		// a button that is a guaranteed no-op is hidden rather than shown inert.
		if(emptySecondaryButton!=null)
			emptySecondaryButton.setVisibility(filteredEmpty && CatchUpFill.showFilteredEmptyLoadOlder(fill) ? View.VISIBLE : View.GONE);
		if(filteredEmpty){
			setEmptyText(R.string.catch_up_empty_posts_only);
			if(emptySubtitle!=null)
				emptySubtitle.setText(getResources().getQuantityString(R.plurals.catch_up_empty_posts_only_sub, data.size(), data.size()));
			setEmptyButtonVisible(false);
			emptyPrimaryAction=null;
		}else if(emptyWindow){
			setEmptyText(hasPreviousCatchUp ? R.string.catch_up_empty_window_since : R.string.catch_up_empty_window);
			if(fill.serverEnded){
				// The server has no posts at all for this account; a Load older
				// button here would be a no-op, so the state offers nothing it
				// cannot deliver (spec §6's honesty rules).
				setEmptyButtonVisible(false);
				emptyPrimaryAction=null;
			}else{
				setEmptyButtonText(R.string.catch_up_load_older);
				setEmptyButtonVisible(true);
				emptyPrimaryAction=this::loadOlderPosts;
			}
		}else{
			emptyPrimaryAction=null;
		}
	}

	private class CatchUpEventListener extends EventListener{
		@Subscribe
		@Override
		public void onStatusCreated(StatusCreatedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			// Spec §3: the snapshot is frozen at open. New posts never insert into
			// Catch up, and the "Posted · Undo" snackbar is a Home affordance.
		}

		@Subscribe
		@Override
		public void onStatusDisplaySettingsChanged(StatusDisplaySettingsChangedEvent ev){
			if(!ev.accountID.equals(accountID))
				return;
			if(!loaded || fillRunning)
				return;
			// The tab's view filters changed: rebuild the grouping from the raw
			// statuses already fetched — no refetch, cursors untouched (spec §4).
			updateScopeAndSummary();
			buildList();
		}
	}
}
