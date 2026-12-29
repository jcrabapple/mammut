package org.joinmastodon.android.api;

import android.os.Looper;

import org.joinmastodon.android.E;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.api.requests.statuses.SetStatusBookmarked;
import org.joinmastodon.android.api.requests.statuses.SetStatusFavorited;
import org.joinmastodon.android.api.requests.statuses.SetStatusReblogged;
import org.joinmastodon.android.events.StatusCountersUpdatedEvent;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;

import java.util.HashMap;
import java.util.function.Consumer;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class StatusInteractionController{
	private final String accountID;

	// MOSHIDON: for remote interactions
	private final boolean updateCounters;

	private final HashMap<String, SetStatusFavorited> runningFavoriteRequests=new HashMap<>();
	private final HashMap<String, SetStatusReblogged> runningReblogRequests=new HashMap<>();
	private final HashMap<String, SetStatusBookmarked> runningBookmarkRequests=new HashMap<>();

	public StatusInteractionController(String accountID, /* MOSHIDON */ boolean updateCounters){
		this.accountID=accountID;
		// MOSHIDON:
		this.updateCounters=updateCounters;
	}

	// MOSHIDON: may the overflow helps us all
	public StatusInteractionController(String accountID){
		this(accountID, true);
	}

	// MOSHIDON:
	public void setFavorited(Status status, boolean favorited){
		setFavorited(status, favorited, r->{});
	}


	public void setFavorited(Status status, boolean favorited, Consumer<Status> cb){
		if(!Looper.getMainLooper().isCurrentThread())
			throw new IllegalStateException("Can only be called from main thread");

		SetStatusFavorited current=runningFavoriteRequests.remove(status.id);
		if(current!=null){
			current.cancel();
		}
		SetStatusFavorited[] reqHolder=new SetStatusFavorited[1];
		SetStatusFavorited req=(SetStatusFavorited) new SetStatusFavorited(status.id, favorited)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Status result){
						if(runningFavoriteRequests.get(status.id)==reqHolder[0])
							runningFavoriteRequests.remove(status.id);

						// MOSHIDON:
						cb.accept(result);
						if(updateCounters) E.post(new StatusCountersUpdatedEvent(result, StatusCountersUpdatedEvent.CounterType.FAVORITES));
					}

					@Override
					public void onError(ErrorResponse error){
						if(runningFavoriteRequests.get(status.id)==reqHolder[0])
							runningFavoriteRequests.remove(status.id);
						error.showToast(MastodonApp.context);
						status.favourited=!favorited;
						if(favorited)
							status.favouritesCount--;
						else
							status.favouritesCount++;

						// MOSHIDON:
						cb.accept(status);
						if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.FAVORITES));
					}
				})
				.exec(accountID);
		reqHolder[0]=req;
		runningFavoriteRequests.put(status.id, req);
		status.favourited=favorited;
		if(favorited)
			status.favouritesCount++;
		else
			status.favouritesCount--;

		// MOSHIDON:
		if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.FAVORITES));
	}

	// MOSHIDON:
	public String getAccountID() {
		return accountID;
	}

	// MOSHIDON: we use more parameters
	public void setReblogged(Status status, boolean reblogged, StatusPrivacy visibility, Consumer<Status> cb){
		if(!Looper.getMainLooper().isCurrentThread())
			throw new IllegalStateException("Can only be called from main thread");

		SetStatusReblogged current=runningReblogRequests.remove(status.id);
		if(current!=null){
			current.cancel();
		}
		// MOSHIDON: more parameters
		SetStatusReblogged[] reqHolder=new SetStatusReblogged[1];
		SetStatusReblogged req=(SetStatusReblogged) new SetStatusReblogged(status.id, reblogged, visibility)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Status result){
						if(runningReblogRequests.get(status.id)==reqHolder[0])
							runningReblogRequests.remove(status.id);

						// MOSHIDON:
						cb.accept(result);
						if(updateCounters) E.post(new StatusCountersUpdatedEvent(result, StatusCountersUpdatedEvent.CounterType.REBLOGS));
					}

					@Override
					public void onError(ErrorResponse error){
						if(runningReblogRequests.get(status.id)==reqHolder[0])
							runningReblogRequests.remove(status.id);
						error.showToast(MastodonApp.context);
						status.reblogged=!reblogged;
						if(reblogged)
							status.reblogsCount--;
						else
							status.reblogsCount++;

						// MOSHIDON
						cb.accept(status);

						if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.REBLOGS));
					}
				})
				.exec(accountID);
		reqHolder[0]=req;
		runningReblogRequests.put(status.id, req);
		status.reblogged=reblogged;
		if(reblogged)
			status.reblogsCount++;
		else
			status.reblogsCount--;

		// MOSHIDON:
		if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.REBLOGS));
	}

	public void setBookmarked(Status status, boolean bookmarked){
		if(!Looper.getMainLooper().isCurrentThread())
			throw new IllegalStateException("Can only be called from main thread");

		SetStatusBookmarked current=runningBookmarkRequests.remove(status.id);
		if(current!=null){
			current.cancel();
		}
		SetStatusBookmarked[] reqHolder=new SetStatusBookmarked[1];
		SetStatusBookmarked req=(SetStatusBookmarked) new SetStatusBookmarked(status.id, bookmarked)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Status result){
						if(runningBookmarkRequests.get(status.id)==reqHolder[0])
							runningBookmarkRequests.remove(status.id);
						if(updateCounters) E.post(new StatusCountersUpdatedEvent(result, StatusCountersUpdatedEvent.CounterType.BOOKMARKS));
					}

					@Override
					public void onError(ErrorResponse error){
						if(runningBookmarkRequests.get(status.id)==reqHolder[0])
							runningBookmarkRequests.remove(status.id);
						error.showToast(MastodonApp.context);
						status.bookmarked=!bookmarked;
						if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.BOOKMARKS));
					}
				})
				.exec(accountID);
		reqHolder[0]=req;
		runningBookmarkRequests.put(status.id, req);
		status.bookmarked=bookmarked;

		// MOSHIDON:
		if(updateCounters) E.post(new StatusCountersUpdatedEvent(status, StatusCountersUpdatedEvent.CounterType.BOOKMARKS));
	}
}
