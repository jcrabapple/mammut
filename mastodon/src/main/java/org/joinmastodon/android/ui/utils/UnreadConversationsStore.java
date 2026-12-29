package org.joinmastodon.android.ui.utils;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.joinmastodon.android.api.requests.conversations.GetConversations;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.HeaderPaginationList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

/**
 * Account-scoped in-process source of truth for the unread Direct Messages count.
 * Reuses {@link UnreadNotificationStore.Tracker} so stale in-flight refreshes cannot
 * overwrite newer counts or cross account boundaries.
 */
public class UnreadConversationsStore{
	public interface Listener{
		void onUnreadConversationsCountChanged(int count, boolean more);
	}

	public static final long REFRESH_TTL_MS=UnreadNotificationStore.REFRESH_TTL_MS;

	private static final Map<String, List<Listener>> accountListeners=new HashMap<>();
	private static final Handler mainHandler=new Handler(Looper.getMainLooper());
	private static final UnreadNotificationStore.Tracker tracker=new UnreadNotificationStore.Tracker(SystemClock::elapsedRealtime);
	private static final Set<String> cacheSeedRequested=Collections.synchronizedSet(new HashSet<>());

	private UnreadConversationsStore(){}

	public static void addListener(Listener listener, String accountID){
		if(accountID==null)
			return;
		synchronized(accountListeners){
			accountListeners.computeIfAbsent(accountID, k->new CopyOnWriteArrayList<>()).add(listener);
		}
		UnreadNotificationStore.Tracker.State snapshot=tracker.snapshot(accountID);
		if(snapshot.known){
			listener.onUnreadConversationsCountChanged(snapshot.count, snapshot.more);
		}else{
			seedFromCacheIfUnknown(accountID);
		}
	}

	public static void removeListener(Listener listener){
		synchronized(accountListeners){
			for(List<Listener> l:accountListeners.values())
				l.remove(listener);
		}
	}

	public static boolean isFresh(String accountID){
		return tracker.isFresh(accountID, REFRESH_TTL_MS);
	}

	public static void refresh(String accountID){
		refresh(accountID, false);
	}

	public static void refresh(String accountID, boolean force){
		if(accountID==null)
			return;
		seedFromCacheIfUnknown(accountID);
		long generation=tracker.tryBeginRefresh(accountID, REFRESH_TTL_MS, force);
		if(generation==UnreadNotificationStore.Tracker.SKIPPED)
			return;
		new GetConversations(null, 40)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(HeaderPaginationList<Conversation> result){
						CountSummary summary=CountSummary.fromList(result, result.nextPageUri!=null);
						if(tracker.complete(accountID, generation, summary.count, summary.more)){
							AccountSession session=AccountSessionManager.getInstance().tryGetAccount(accountID);
							if(session!=null)
								session.getCacheController().putConversations(result, true);
							dispatch(accountID);
						}
					}

					@Override
					public void onError(ErrorResponse error){
						// Release in-flight guard without advancing lastSuccessMs so the next navigation retries.
						tracker.fail(accountID, generation);
					}
				})
				.exec(accountID);
	}

	private static void seedFromCacheIfUnknown(String accountID){
		if(accountID==null || tracker.snapshot(accountID).known)
			return;
		AccountSession session=AccountSessionManager.getInstance().tryGetAccount(accountID);
		if(session==null || !cacheSeedRequested.add(accountID))
			return;
		session.getCacheController().getUnreadConversationsCount(count->{
			if(tracker.seedIfUnknown(accountID, count, false))
				dispatch(accountID);
		});
	}

	public static void publish(String accountID, int newCount, boolean newMore){
		publish(accountID, newCount, newMore, true);
	}

	public static void publish(String accountID, int newCount, boolean newMore, boolean markFresh){
		if(accountID==null)
			return;
		tracker.publish(accountID, newCount, newMore, markFresh);
		dispatch(accountID);
	}

	public static void publishFromList(String accountID, List<Conversation> conversations, boolean hasMorePages){
		publishFromList(accountID, conversations, hasMorePages, true);
	}

	public static void publishFromList(String accountID, List<Conversation> conversations, boolean hasMorePages, boolean fromNetwork){
		CountSummary summary=CountSummary.fromList(conversations, hasMorePages);
		publish(accountID, summary.count, summary.more, fromNetwork);
	}

	private static void dispatch(String accountID){
		List<Listener> scoped;
		synchronized(accountListeners){
			scoped=accountListeners.containsKey(accountID) ? new ArrayList<>(accountListeners.get(accountID)) : null;
		}
		if(scoped==null || scoped.isEmpty())
			return;
		runOnMain(()->{
			UnreadNotificationStore.Tracker.State snapshot=tracker.snapshot(accountID);
			if(!snapshot.known)
				return;
			for(Listener l:scoped)
				l.onUnreadConversationsCountChanged(snapshot.count, snapshot.more);
		});
	}

	private static void runOnMain(Runnable r){
		if(Looper.myLooper()==Looper.getMainLooper())
			r.run();
		else
			mainHandler.post(r);
	}

	/**
	 * Pure helper for summarizing unread count and overflow indicator from a page of conversations.
	 */
	public static final class CountSummary{
		public final int count;
		public final boolean more;

		public CountSummary(int count, boolean more){
			this.count=Math.max(0, count);
			this.more=more;
		}

		public static CountSummary fromList(List<Conversation> conversations, boolean hasMorePages){
			if(conversations==null || conversations.isEmpty())
				return new CountSummary(0, false);
			int unread=0;
			for(Conversation c:conversations){
				if(c!=null && c.unread)
					unread++;
			}
			boolean more=hasMorePages && unread>0 && unread==conversations.size();
			return new CountSummary(unread, more);
		}
	}
}
