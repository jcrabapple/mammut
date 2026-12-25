package org.joinmastodon.android.ui.utils;

import android.os.Handler;
import android.os.Looper;

import org.joinmastodon.android.api.requests.conversations.GetConversations;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.HeaderPaginationList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

	private static final Map<String, List<Listener>> accountListeners=new HashMap<>();
	private static final Handler mainHandler=new Handler(Looper.getMainLooper());
	private static final UnreadNotificationStore.Tracker tracker=new UnreadNotificationStore.Tracker();

	private UnreadConversationsStore(){}

	public static void addListener(Listener listener, String accountID){
		synchronized(accountListeners){
			accountListeners.computeIfAbsent(accountID, k->new CopyOnWriteArrayList<>()).add(listener);
		}
		UnreadNotificationStore.Tracker.State snapshot=tracker.snapshot(accountID);
		if(snapshot.known)
			listener.onUnreadConversationsCountChanged(snapshot.count, snapshot.more);
	}

	public static void removeListener(Listener listener){
		synchronized(accountListeners){
			for(List<Listener> l:accountListeners.values())
				l.remove(listener);
		}
	}

	public static void refresh(String accountID){
		if(accountID==null)
			return;
		long generation=tracker.beginEpoch(accountID);
		new GetConversations(null, 40)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(HeaderPaginationList<Conversation> result){
						CountSummary summary=CountSummary.fromList(result, result.nextPageUri!=null);
						if(tracker.complete(accountID, generation, summary.count, summary.more))
							dispatch(accountID);
					}

					@Override
					public void onError(ErrorResponse error){
						// Keep last known count on transient network failure.
					}
				})
				.exec(accountID);
	}

	public static void publish(String accountID, int newCount, boolean newMore){
		if(accountID==null)
			return;
		long generation=tracker.beginEpoch(accountID);
		if(tracker.complete(accountID, generation, newCount, newMore))
			dispatch(accountID);
	}

	public static void publishFromList(String accountID, List<Conversation> conversations, boolean hasMorePages){
		CountSummary summary=CountSummary.fromList(conversations, hasMorePages);
		publish(accountID, summary.count, summary.more);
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
