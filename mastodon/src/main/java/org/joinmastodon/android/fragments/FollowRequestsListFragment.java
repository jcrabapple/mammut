package org.joinmastodon.android.fragments;

import android.os.Bundle;
import android.view.View;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.api.requests.accounts.AcceptFollowRequest;
import org.joinmastodon.android.api.requests.accounts.GetFollowRequests;
import org.joinmastodon.android.api.requests.accounts.RejectFollowRequest;
import org.joinmastodon.android.events.FollowRequestHandledEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Relationship;
import org.parceler.Parcels;

import androidx.annotation.Nullable;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

/**
 * MAMMUT: port from upstream master — the list of pending follow requests, reachable from the
 * notifications toolbar. Rows mirror the notification-request rows instead of master's card UI.
 */
public class FollowRequestsListFragment extends BaseAccountRequestListFragment<Account>{
	public FollowRequestsListFragment(){
		super();
	}

	@Override
	protected int getTitleRes(){
		return R.string.sk_follow_requests;
	}

	@Override
	protected HeaderPaginationRequest<Account> createLoadRequest(@Nullable String maxID, int count){
		return new GetFollowRequests(maxID, count);
	}

	@Override
	protected Account getAccount(Account item){
		return item;
	}

	@Override
	protected int getAcceptButtonContentDescriptionRes(){
		return R.string.sk_accept_follow_request;
	}

	@Override
	protected int getRejectButtonContentDescriptionRes(){
		return R.string.sk_reject_follow_request;
	}

	@Override
	protected void onItemClick(Account item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("profileAccount", Parcels.wrap(item));
		Nav.go(getActivity(), ProfileFragment.class, args);
	}

	@Override
	protected void onAcceptClick(Account item, BaseRequestViewHolder holder){
		handle(item, holder, true);
	}

	@Override
	protected void onRejectClick(Account item, BaseRequestViewHolder holder){
		handle(item, holder, false);
	}

	private void removeAccount(Account acc){
		int index=data.indexOf(acc);
		if(index==-1)
			return;
		data.remove(index);
		adapter.notifyItemRemoved(index);
		if(data.isEmpty() && endMark!=null)
			endMark.setVisibility(View.VISIBLE);
	}

	private void handle(Account acc, BaseRequestViewHolder holder, boolean accepted){
		holder.setButtonsEnabled(false);
		MastodonAPIRequest<Relationship> req=accepted ? new AcceptFollowRequest(acc.id) : new RejectFollowRequest(acc.id);
		req.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Relationship result){
						removeAccount(acc);
						E.post(new FollowRequestHandledEvent(accountID, accepted, acc, result));
					}

					@Override
					public void onError(ErrorResponse error){
						holder.setButtonsEnabled(true);
						error.showToast(getActivity());
					}
				})
				.exec(accountID);
	}
}
