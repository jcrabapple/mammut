package org.joinmastodon.android.fragments;

import java.util.List;

/**
 * MAMMUT: audit R4 F3/F4/F5/F9/F10 — the pure home snapshot fill/pagination/marker state
 * machine (docs/AUDIT-1.3.5-TRIAGE.md §Fix 5, improvement #1: the pagination/marker
 * transitions extracted from the fragment so they are unit-testable). {@link HomeSnapshotFillFragment}
 * owns requests, ingestion side effects and display; every cursor, stop-reason,
 * marker and footer decision lives here.
 *
 * Two cursors are tracked separately (R4 F4):
 *  - {@link State#networkCursor}: the RAW oldest id of the most recent page,
 *    captured BEFORE filtering. A page that filtering empties still advances it,
 *    so the fill can never re-request the same page (the pre-fix repeating page).
 *  - {@link State#extensionCursor}: starts at the oldest kept wrapper, so
 *    window-trimmed stragglers stay re-reachable from "Load older posts"; later
 *    extension pages advance by their own raw oldest.
 */
final class CatchUpFill{
	private CatchUpFill(){}

	enum End{NONE, WINDOW_END, CAP, SERVER_END}
	/** R4 F6: the footer states a fetched-originals fact scoped by the window — no "what the server has" variant exists. */
	enum FooterBody{WINDOW, SINCE, CAP, EXTENDED}

	static final class PageItem{
		final String id;
		final long createdAtMillis;

		PageItem(String id, long createdAtMillis){
			this.id=id;
			this.createdAtMillis=createdAtMillis;
		}
	}

	static final class State{
		int pages;
		int keptCount;
		End end=End.NONE;
		boolean capTruncated;
		boolean serverEnded;
		/** Raw oldest id of the most recent page (pre-filter); drives fill pagination and mid-fill retries. */
		String networkCursor;
		/** Oldest ingested wrapper; seeds the first extension fetch. */
		String oldestKeptID;
		/** Cursor for the next "Load older posts" tap. */
		String extensionCursor;
	}

	static State initialState(){
		return new State();
	}

	/**
	 * Accounts for one fill page. {@code rawIDs} lists EVERY id the server
	 * returned, newest first, before filtering; {@code items} lists the filtered
	 * page's (id, createdAt) in the same order. Returns how many leading items
	 * pass the window and must be ingested.
	 */
	static int onFillPage(State s, List<String> rawIDs, List<PageItem> items, long cutoff,
			int pageSize, int maxPosts, int requestCeiling){
		s.pages++;
		if(!rawIDs.isEmpty())
			s.networkCursor=rawIDs.get(rawIDs.size()-1);
		// Inclusion tests the wrapper's createdAt; pages are newest-first, so every
		// wrapper from the first older-than-cutoff one on is a boundary straggler.
		int keep=items.size();
		for(int i=0;i<items.size();i++){
			if(items.get(i).createdAtMillis<cutoff){
				keep=i;
				break;
			}
		}
		if(keep<items.size()){
			s.keptCount+=keep;
			if(keep>0)
				s.oldestKeptID=items.get(keep-1).id;
			s.end=End.WINDOW_END;
			return keep;
		}
		s.keptCount+=items.size();
		if(!items.isEmpty())
			s.oldestKeptID=items.get(items.size()-1).id;
		if(rawIDs.size()<pageSize){
			// Server pagination end: the only condition under which the fill may
			// stop for a reason other than the window or the cap.
			s.end=End.SERVER_END;
			s.serverEnded=true;
		}else if(s.keptCount>=maxPosts){
			s.end=End.CAP;
			s.capTruncated=true;
		}else if(s.pages>=requestCeiling){
			// Coincides with the cap by construction: ceiling x pageSize = maxPosts.
			s.end=End.CAP;
			s.capTruncated=true;
		}
		return keep;
	}

	/** The fragment trimmed `data` to the cap; the kept-oldest cursor must follow the trim. */
	static void noteCapTrim(State s, String trimmedOldestKeptID){
		s.oldestKeptID=trimmedOldestKeptID;
	}

	/** Called once when the fill ends: the first extension re-reads from the oldest kept wrapper. */
	static void prepareExtension(State s){
		s.extensionCursor=s.oldestKeptID;
	}

	/**
	 * Accounts for one extension page. An empty raw page is the server's own
	 * pagination end; anything else advances the extension cursor to the page's
	 * raw oldest so a page that filtering emptied can never repeat either.
	 */
	static void onExtensionPage(State s, List<String> rawIDs, List<PageItem> items){
		if(rawIDs.isEmpty()){
			s.serverEnded=true;
			return;
		}
		s.extensionCursor=rawIDs.get(rawIDs.size()-1);
		if(!items.isEmpty())
			s.oldestKeptID=items.get(items.size()-1).id;
	}

	static final class SessionWindow{
		final long windowStart;
		final long fillStartedAt;
		final boolean hasPreviousCatchUp;
		final boolean markerCommitted;

		SessionWindow(long windowStart, long fillStartedAt, boolean hasPreviousCatchUp, boolean markerCommitted){
			this.windowStart=windowStart;
			this.fillStartedAt=fillStartedAt;
			this.hasPreviousCatchUp=hasPreviousCatchUp;
			this.markerCommitted=markerCommitted;
		}
	}

	/**
	 * R4 F5: only a fill that ran to a non-cap stop advanced the whole window the
	 * reader asked about. A CAP-truncated fill leaves the marker where it was, so
	 * the unseen remainder of the window is still inside the next catch-up.
	 */
	static boolean shouldAdvanceMarker(State s){
		return s.end!=End.NONE && !s.capTruncated;
	}

	/**
	 * Returns true when a completed fill should persist {@code fillStartedAt} as
	 * the new {@code catchUpLastAt} marker: the fill finished without cap truncation,
	 * {@code fillStartedAt} is valid, and the marker has not yet been committed in
	 * this session.
	 */
	static boolean shouldCommitMarker(State s, boolean markerCommitted, long fillStartedAt){
		return !markerCommitted && fillStartedAt>0 && shouldAdvanceMarker(s);
	}

	/**
	 * Resolves the active Catch Up window for a fill. When an existing session
	 * window is already initialized (for example restored across a configuration
	 * change or view recreation), it is preserved instead of recomputed from
	 * {@code lastAt}; otherwise a fresh window is computed from {@code now} and
	 * {@code lastAt}.
	 */
	static SessionWindow resolveSessionWindow(long now, long lastAt, long windowMs,
			long existingWindowStart, long existingFillStartedAt, boolean existingHasPreviousCatchUp,
			boolean existingMarkerCommitted){
		if(existingWindowStart>0 && existingFillStartedAt>0){
			return new SessionWindow(existingWindowStart, existingFillStartedAt, existingHasPreviousCatchUp, existingMarkerCommitted);
		}
		return new SessionWindow(
				windowStart(now, lastAt, windowMs),
				now,
				hasPreviousCatchUp(now, lastAt, windowMs),
				false);
	}

	/** R4 F9: a marker from the future (clock skew, restored backup) is rejected; the window falls back to the 24h floor. */
	static long windowStart(long now, long lastAt, long windowMs){
		long floor=now-windowMs;
		if(lastAt<=0 || lastAt>now || lastAt<=floor)
			return floor;
		return lastAt;
	}

	static boolean hasPreviousCatchUp(long now, long lastAt, long windowMs){
		long floor=now-windowMs;
		return lastAt>0 && lastAt<=now && lastAt>floor;
	}

	/** R4 F6: the footer states what Mammut fetched — scoped by the window when there is one, plain once extended. */
	static FooterBody footerBody(boolean extended, End end, boolean hasPreviousCatchUp){
		if(extended)
			return FooterBody.EXTENDED;
		if(end==End.CAP)
			return FooterBody.CAP;
		return hasPreviousCatchUp ? FooterBody.SINCE : FooterBody.WINDOW;
	}

	static final class FillProgress{
		final int pagesFetched;
		final int maxPages;
		final int postsScanned;
		final boolean determinate;

		FillProgress(int pagesFetched, int maxPages, int postsScanned, boolean determinate){
			this.pagesFetched=pagesFetched;
			this.maxPages=maxPages;
			this.postsScanned=postsScanned;
			this.determinate=determinate;
		}
	}

	/** Computes bounded incremental loading progress for both Catch Up and Top Links fills. */
	static FillProgress progress(State s, int requestCeiling){
		int ceiling=Math.max(1, requestCeiling);
		int pages=Math.max(0, Math.min(s.pages, ceiling));
		int posts=Math.max(0, s.keptCount);
		boolean determinate=pages>0 && s.end==End.NONE;
		return new FillProgress(pages, ceiling, posts, determinate);
	}

	/** R4 F10: a filtered-to-empty "Load older posts" is offered only while the server may still have something older. */
	static boolean showFilteredEmptyLoadOlder(State s){
		return !s.serverEnded;
	}
}
