package org.joinmastodon.android.fragments;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.HeaderPaginationRequest;
import org.joinmastodon.android.api.requests.notifications.GetNotificationRequests;
import org.joinmastodon.android.api.requests.notifications.RespondToNotificationRequest;
import org.joinmastodon.android.events.NotificationRequestRespondedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.NotificationRequest;
import org.joinmastodon.android.ui.Snackbar;
import org.parceler.Parcels;

import androidx.annotation.Nullable;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class NotificationRequestsFragment extends BaseAccountRequestListFragment<NotificationRequest>{
	public NotificationRequestsFragment(){
		super();
	}

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		E.register(this);
	}

	@Override
	public void onDestroy(){
		E.unregister(this);
		super.onDestroy();
	}

	@Override
	protected int getTitleRes(){
		return R.string.filtered_notifications;
	}

	@Override
	protected HeaderPaginationRequest<NotificationRequest> createLoadRequest(@Nullable String maxID, int count){
		return new GetNotificationRequests(maxID);
	}

	@Override
	protected Account getAccount(NotificationRequest item){
		return item.account;
	}

	@Override
	protected int getAcceptButtonContentDescriptionRes(){
		return R.string.allow_notifications;
	}

	@Override
	protected int getRejectButtonContentDescriptionRes(){
		return R.string.mute_notifications;
	}

	@SuppressLint("DefaultLocale")
	@Override
	protected void bindBadge(TextView badge, NotificationRequest item){
		badge.setVisibility(View.VISIBLE);
		badge.setText(item.notificationsCount>99 ? String.format("%d+", 99) : String.format("%d", item.notificationsCount));
	}

	@Override
	protected void onItemClick(NotificationRequest item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelable("targetAccount", Parcels.wrap(item.account));
		args.putString("requestID", item.id);
		Nav.go(getActivity(), AccountNotificationsListFragment.class, args);
	}

	@Override
	protected void onAcceptClick(NotificationRequest item, BaseRequestViewHolder holder){
		acceptOrDecline(item, true);
	}

	@Override
	protected void onRejectClick(NotificationRequest item, BaseRequestViewHolder holder){
		acceptOrDecline(item, false);
	}

	@Subscribe
	public void onNotificationRequestResponded(NotificationRequestRespondedEvent ev){
		if(adapter==null || !ev.accountID.equals(accountID))
			return;
		for(int i=0;i<data.size();i++){
			if(data.get(i).id.equals(ev.requestID)){
				data.remove(i);
				adapter.notifyItemRemoved(i);
				return;
			}
		}
		for(NotificationRequest nr:preloadedData){
			if(nr.id.equals(ev.requestID)){
				preloadedData.remove(nr);
				break;
			}
		}
	}

	private void acceptOrDecline(NotificationRequest item, boolean accept){
		new RespondToNotificationRequest(item.id, accept)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Void result){
						int pos=data.indexOf(item);
						if(pos!=-1){
							data.remove(pos);
							adapter.notifyItemRemoved(pos);
						}
						new Snackbar.Builder(getActivity())
								.setText(getString(accept ? R.string.notifications_allowed : R.string.notifications_muted, item.account.displayName))
								.show();
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(getActivity());
					}
				})
				.wrapProgress(getActivity(), R.string.loading, false)
				.exec(accountID);
	}
}
