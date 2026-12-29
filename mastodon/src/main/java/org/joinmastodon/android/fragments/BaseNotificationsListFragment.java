package org.joinmastodon.android.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.StatusCountersUpdatedEvent;
import org.joinmastodon.android.events.StatusUpdatedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.NotificationType;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.model.viewmodel.NotificationViewModel;
import org.joinmastodon.android.ui.displayitems.FollowRequestActionsDisplayItem;
import org.joinmastodon.android.ui.displayitems.InlineStatusStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.NotificationHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.NotificationWithButtonStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.ReblogOrReplyLineCustomStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.parceler.Parcels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import androidx.annotation.Nullable;
import me.grishka.appkit.Nav;

public abstract class BaseNotificationsListFragment extends BaseStatusListFragment<NotificationViewModel>{
	protected String maxID;
	protected View endMark;
	private EventListener eventListener=new EventListener();
	private final NotificationIndex notificationIndex=new NotificationIndex();

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		E.register(eventListener);
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		E.unregister(eventListener);
	}

	@Override
	protected List<StatusDisplayItem> buildDisplayItems(NotificationViewModel n){
		StatusDisplayItem titleItem;
		if(n.notification.type==NotificationType.MENTION){
			if(n.status!=null){
				boolean replyToSelf=AccountSessionManager.get(accountID).self.id.equals(n.status.inReplyToAccountId);
				int icon=replyToSelf ? R.drawable.ic_reply_wght700_20px : R.drawable.ic_alternate_email_wght700fill1_20px;
				if(n.status.visibility==StatusPrivacy.DIRECT){
					// MOSHIDON: we use our custom reply or reblog line
					titleItem=new ReblogOrReplyLineCustomStatusDisplayItem(n.getID(), this, getActivity(), getString(replyToSelf ? R.string.private_reply : R.string.private_mention), null, icon);
				}else{
					// MOSHIDON: we use our custom reply or reblog line
					titleItem=new ReblogOrReplyLineCustomStatusDisplayItem(n.getID(), this, getActivity(), getString(replyToSelf ? R.string.post_header_reply : R.string.post_header_mention), null, icon);
				}
			}else{
				titleItem=null;
			}
		}else if(n.notification.type==NotificationType.STATUS){
			if(n.status!=null)
				// MOSHIDON: we use our custom reply or reblog line
				titleItem=new ReblogOrReplyLineCustomStatusDisplayItem(n.getID(), this, getActivity(), getString(R.string.user_just_posted, n.status.account.displayName), n.status.account.emojis, R.drawable.ic_notifications_wght700fill1_20px);
			else
				titleItem=null;
		}else if(n.notification.type==NotificationType.QUOTE){
			if(n.status!=null)
				// MOSHIDON: we use our custom reply or reblog line
				titleItem=new ReblogOrReplyLineCustomStatusDisplayItem(n.getID(), this, getActivity(), getString(R.string.user_quoted_post, n.status.account.displayName), n.status.account.emojis, R.drawable.ic_notifications_wght700fill1_20px);
			else
				titleItem=null;
		}else{
			if(n.notification.type==NotificationType.SEVERED_RELATIONSHIPS || n.notification.type==NotificationType.MODERATION_WARNING)
				titleItem=new NotificationWithButtonStatusDisplayItem(n.getID(), this, getActivity(), n, accountID);
			else
				titleItem=new NotificationHeaderStatusDisplayItem(n.getID(), this, getActivity(), n, accountID);
		}
		if(n.status!=null){
			if(titleItem!=null && n.notification.type!=NotificationType.STATUS && n.notification.type!=NotificationType.MENTION && n.notification.type!=NotificationType.QUOTE){
				InlineStatusStatusDisplayItem inlineItem=new InlineStatusStatusDisplayItem(n.getID(), this, getActivity(), n.status, accountID);
				inlineItem.removeTopPadding=true;
				return List.of(titleItem, inlineItem);
			}else{
				// MAMMUT: phase 1 port from upstream master — spectator mode removes the interaction footer
				int flags=titleItem!=null ? StatusDisplayItem.FLAG_NO_IN_REPLY_TO : 0;
				if(GlobalUserPreferences.spectatorMode)
					flags|=StatusDisplayItem.FLAG_NO_FOOTER;
				// MAMMUT: port from upstream master
				if(!GlobalUserPreferences.showMediaPreview)
					flags|=StatusDisplayItem.FLAG_NO_MEDIA_PREVIEW;
				ArrayList<StatusDisplayItem> items=StatusDisplayItem.buildItems(this, getActivity(), n.status, accountID, n, knownAccounts, flags);
				if(titleItem!=null)
					items.add(0, titleItem);
				return items;
			}
		}else if(titleItem!=null){
			if(n.notification.type==NotificationType.FOLLOW_REQUEST)
				return List.of(titleItem, new FollowRequestActionsDisplayItem(n.getID(), this, getActivity(), n));
			return List.of(titleItem);
		}else{
			return List.of();
		}
	}

	@Override
	protected void addAccountToKnown(NotificationViewModel s){
		for(Account a:s.accounts){
			if(!knownAccounts.containsKey(a.id))
				knownAccounts.put(a.id, a);
		}
		if(s.status!=null && !knownAccounts.containsKey(s.status.account.id))
			knownAccounts.put(s.status.account.id, s.status.account);
	}

	@Override
	public void onItemClick(String id){
		NotificationViewModel n=getNotificationByID(id);
		if(n==null)
			return;
		if(n.status!=null){
			Status status=n.status;
			navigateToStatus(status);
		}else if(n.accounts!=null && !n.accounts.isEmpty()){
			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putParcelable("profileAccount", Parcels.wrap(n.accounts.get(0)));
			Nav.go(getActivity(), ProfileFragment.class, args);
		}
	}

	@Override
	public void onItemClick(String id, boolean quote){
		NotificationViewModel n=getNotificationByID(id);
		if(n==null)
			return;
		if(n.status!=null){
			Status status=n.status;
			navigateToStatus(quote ? status.quote.quotedStatus : status);
		}else{
			super.onItemClick(id, quote);
		}
	}

	@Override
	protected Status asStatus(NotificationViewModel s){
		return s.status;
	}

	@Override
	public void onAppendItems(List<NotificationViewModel> items){
		notificationIndex.appendAll(items);
		super.onAppendItems(items);
	}

	@Override
	public void onClearItems(){
		super.onClearItems();
		notificationIndex.clear();
	}

	@Override
	protected void prependItems(List<NotificationViewModel> items, boolean notify){
		notificationIndex.prependAll(items);
		super.prependItems(items, notify);
	}

	protected NotificationViewModel getNotificationByID(String id){
		return notificationIndex.get(id);
	}

	public void removeNotification(NotificationViewModel n){
		if(data.remove(n))
			notificationIndex.remove(n, data);
		preloadedData.remove(n);
		int index=-1;
		for(int i=0; i<displayItems.size(); i++){
			if(n.getID().equals(displayItems.get(i).parentID)){
				index=i;
				break;
			}
		}
		if(index==-1)
			return;
		int lastIndex;
		for(lastIndex=index; lastIndex<displayItems.size(); lastIndex++){
			if(!displayItems.get(lastIndex).parentID.equals(n.getID()))
				break;
		}
		displayItems.subList(index, lastIndex).clear();
		adapter.notifyItemRangeRemoved(index, lastIndex-index);
	}

	@Override
	protected View onCreateFooterView(LayoutInflater inflater){
		View v=inflater.inflate(R.layout.load_more_with_end_mark, null);
		endMark=v.findViewById(R.id.end_mark);
		endMark.setVisibility(View.GONE);
		return v;
	}

	public class EventListener{
		@Subscribe
		public void onStatusUpdated(StatusUpdatedEvent ev){
			Status status=ev.status;

			ArrayList<NotificationViewModel> statusesForDisplayItems=new ArrayList<>();
			for(int i=0;i<data.size();i++){
				NotificationViewModel nvm=data.get(i);
				if(nvm.status==null)
					continue;
				Status s=nvm.status;
				if(s.id.equals(status.id)){
					nvm.status=status;
					statusesForDisplayItems.add(nvm);
				}
			}
			for(int i=0;i<preloadedData.size();i++){
				NotificationViewModel nvm=preloadedData.get(i);
				if(nvm.status!=null && nvm.status.id.equals(status.id)){
					nvm.status=status;
				}
			}

			if(statusesForDisplayItems.isEmpty())
				return;

			for(NotificationViewModel s:statusesForDisplayItems)
				rebindNotification(s);
		}

		// MAMMUT: audit R3 F4 — favorite/boost/bookmark failures restore the model and post
		// this event; without a handler the notification rows kept the optimistic tint/count
		// until an unrelated rebind. Mirrors StatusListFragment's counter-event handling.
		@Subscribe
		public void onStatusCountersUpdated(StatusCountersUpdatedEvent ev){
			List<NotificationViewModel> affected=CounterRebind.apply(data, preloadedData, ev);
			for(NotificationViewModel s:affected)
				rebindNotification(s);
		}
	}

	private void rebindNotification(NotificationViewModel s){
		int i=0;
		for(StatusDisplayItem item:displayItems){
			if(item.parentID.equals(s.getID())){
				int start=i;
				for(;i<displayItems.size();i++){
					if(!displayItems.get(i).parentID.equals(s.getID()))
						break;
				}
				List<StatusDisplayItem> postItems=displayItems.subList(start, i);
				postItems.clear();
				postItems.addAll(buildDisplayItems(s));
				int oldSize=i-start, newSize=postItems.size();
				if(oldSize==newSize){
					adapter.notifyItemRangeChanged(start, newSize);
				}else if(oldSize<newSize){
					adapter.notifyItemRangeChanged(start, oldSize);
					adapter.notifyItemRangeInserted(start+oldSize, newSize-oldSize);
				}else{
					adapter.notifyItemRangeChanged(start, newSize);
					adapter.notifyItemRangeRemoved(start+newSize, oldSize-newSize);
				}
				break;
			}
			i++;
		}
	}

	/**
	 * MAMMUT: audit R3 F4 — pure part of the counter-rollback path: applies the updated
	 * counters to every notification row referencing the status (including preloaded
	 * rows) and returns the visible rows that need a rebind. Unit testable without a
	 * RecyclerView.
	 */
	public static class CounterRebind{
		public static List<NotificationViewModel> apply(List<NotificationViewModel> data, List<NotificationViewModel> preloadedData, StatusCountersUpdatedEvent ev){
			ArrayList<NotificationViewModel> affected=new ArrayList<>();
			for(NotificationViewModel nvm:data){
				if(nvm.status!=null && nvm.status.id.equals(ev.id)){
					nvm.status.update(ev);
					affected.add(nvm);
				}
			}
			for(NotificationViewModel nvm:preloadedData){
				if(nvm.status!=null && nvm.status.id.equals(ev.id))
					nvm.status.update(ev);
			}
			return affected;
		}
	}

	/**
	 * O(1) notification-ID index scoped strictly to active loaded notifications ({@code data}),
	 * preserving first-match lookup semantics while avoiding per-frame linear scans.
	 */
	static final class NotificationIndex{
		private final HashMap<String, NotificationViewModel> byID=new HashMap<>();

		@Nullable
		private static String idOf(@Nullable NotificationViewModel n){
			if(n==null || n.notification==null)
				return null;
			return n.getID();
		}

		@Nullable
		NotificationViewModel get(@Nullable String id){
			return id==null ? null : byID.get(id);
		}

		void appendAll(@Nullable List<NotificationViewModel> items){
			if(items==null)
				return;
			for(int i=0; i<items.size(); i++){
				NotificationViewModel n=items.get(i);
				String id=idOf(n);
				if(id!=null)
					byID.putIfAbsent(id, n);
			}
		}

		void prependAll(@Nullable List<NotificationViewModel> items){
			if(items==null)
				return;
			for(int i=items.size()-1; i>=0; i--){
				NotificationViewModel n=items.get(i);
				String id=idOf(n);
				if(id!=null)
					byID.put(id, n);
			}
		}

		void remove(@Nullable NotificationViewModel n, @Nullable List<NotificationViewModel> remainingData){
			String id=idOf(n);
			if(id==null)
				return;
			if(byID.remove(id, n) && remainingData!=null){
				for(int i=0; i<remainingData.size(); i++){
					NotificationViewModel candidate=remainingData.get(i);
					if(id.equals(idOf(candidate))){
						byID.put(id, candidate);
						break;
					}
				}
			}
		}

		void clear(){
			byID.clear();
		}

		void rebuild(@Nullable List<NotificationViewModel> data){
			byID.clear();
			appendAll(data);
		}

		int size(){
			return byID.size();
		}
	}
}
