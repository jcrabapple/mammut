package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;

import com.squareup.otto.Subscribe;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.CacheController;
import org.joinmastodon.android.api.requests.conversations.DeleteConversation;
import org.joinmastodon.android.api.requests.conversations.GetConversations;
import org.joinmastodon.android.api.requests.conversations.MarkConversationAsRead;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.PollUpdatedEvent;
import org.joinmastodon.android.events.RemoveAccountPostsEvent;
import org.joinmastodon.android.events.StatusCountersUpdatedEvent;
import org.joinmastodon.android.events.StatusCreatedEvent;
import org.joinmastodon.android.events.StatusDeletedEvent;
import org.joinmastodon.android.events.StatusMuteChangedEvent;
import org.joinmastodon.android.events.StatusUpdatedEvent;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.HeaderPaginationList;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.StatusPrivacy;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.Snackbar;
import org.joinmastodon.android.ui.displayitems.DeletedConversationStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.ReblogOrReplyLineCustomStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.utils.NavToolbarUtils;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.utils.UnreadConversationsStore;
import org.parceler.Parcels;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;

/**
 * Dedicated Direct Messages inbox backed by Mastodon's {@code /api/v1/conversations} API
 * and per-account SQLite caching in {@link CacheController}.
 */
public class ConversationsListFragment extends BaseStatusListFragment<Conversation>{
	private String nextPageMaxID;
	private View endMark;
	private boolean cacheLoaded;
	private boolean backgroundRefreshing;
	private APIRequest<?> backgroundRefreshRequest;
	private final RefreshCoordinator refreshCoordinator=new RefreshCoordinator();
	private final HashSet<String> markingReadIDs=new HashSet<>();
	private final ConversationIndex conversationIndex=new ConversationIndex();
	private final EventListener eventListener=new EventListener();

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		E.register(eventListener);
		setHasOptionsMenu(true);
	}

	@Override
	public void onDestroy(){
		super.onDestroy();
		E.unregister(eventListener);
		cancelBackgroundRefresh();
	}

	private void cancelBackgroundRefresh(){
		if(backgroundRefreshRequest!=null){
			backgroundRefreshRequest.cancel();
			backgroundRefreshRequest=null;
		}
		backgroundRefreshing=false;
	}

	@Override
	protected void onShown(){
		super.onShown();
		if(refreshCoordinator.onShown(loaded, isLoadOrRefreshRunning(), canRefreshWithoutUpsettingUser())){
			refreshFromNetwork(itemsPerPage, true);
		}
	}

	@Override
	protected void onHidden(){
		super.onHidden();
		refreshCoordinator.onHidden();
	}

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		setTitle(R.string.nav_destination_direct_messages);
		setSubtitle(R.string.nav_subtitle_direct_messages);
		setEmptyText(R.string.direct_messages_empty);
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);

		list.addItemDecoration(new RecyclerView.ItemDecoration(){
			private final Paint paint=new Paint();
			private final Rect tmpRect=new Rect();

			{
				paint.setColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3SurfaceVariant));
			}

			@Override
			public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state){
				if(!conversationIndex.hasUnread())
					return;
				for(int i=0;i<parent.getChildCount();i++){
					View child=parent.getChildAt(i);
					if(parent.getChildViewHolder(child) instanceof StatusDisplayItem.Holder<?> holder){
						Conversation conv=getConversationByID(holder.getItemID());
						if(conv!=null && conv.unread){
							parent.getDecoratedBoundsWithMargins(child, tmpRect);
							c.drawRect(tmpRect, paint);
						}
					}
				}
			}
		}, 0);

		if(getParentFragment() instanceof HomeFragment){
			NavToolbarUtils.addAvatarButton(getActivity(), getToolbar(), getParentFragment(), accountID);
		}
	}

	@Override
	protected View onCreateFooterView(LayoutInflater inflater){
		View v=inflater.inflate(R.layout.load_more_with_end_mark, null);
		endMark=v.findViewById(R.id.end_mark);
		endMark.setVisibility(View.GONE);
		return v;
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.conversations, menu);
		if(getParentFragment() instanceof HomeFragment)
			inflater.inflate(R.menu.nav_toolbar, menu);
		UiUtils.enableOptionsMenuIcons(getActivity(), menu, R.id.new_direct_message, R.id.nav_search);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		int id=item.getItemId();
		if(id==R.id.new_direct_message){
			openNewDirectMessageComposer();
			return true;
		}
		if(id==R.id.nav_search){
			NavToolbarUtils.openDiscover(getActivity(), accountID);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	private void openNewDirectMessageComposer(){
		Activity activity=getActivity();
		if(activity==null)
			return;
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putSerializable("visibility", StatusPrivacy.DIRECT);
		Nav.go(activity, ComposeFragment.class, args);
	}

	@Override
	protected void doLoadData(int offset, int count){
		cancelBackgroundRefresh();
		if(endMark!=null && !refreshing)
			endMark.setVisibility(View.GONE);

		if(offset==0 && !refreshing && !cacheLoaded){
			cacheLoaded=true;
			CacheController cache=AccountSessionManager.getInstance().getAccount(accountID).getCacheController();
			cache.getCachedConversations(new Callback<>(){
				@Override
				public void onSuccess(List<Conversation> cached){
					if(getActivity()==null)
						return;
					if(cached!=null && !cached.isEmpty()){
						nextPageMaxID=null;
						onDataLoaded(cached, false);
						if(shouldRefreshNetworkAfterCacheLoad(true, refreshing, UnreadConversationsStore.isFresh(accountID))){
							UnreadConversationsStore.publishFromList(accountID, cached, false, false);
							refreshFromNetwork(count, true);
						}
					}else{
						loadFromNetwork(null, count);
					}
				}

				@Override
				public void onError(ErrorResponse error){
					if(getActivity()==null)
						return;
					loadFromNetwork(null, count);
				}
			});
			return;
		}

		if(offset==0){
			nextPageMaxID=null;
			loadFromNetwork(null, count);
		}else{
			if(nextPageMaxID==null){
				onDataLoaded(List.of(), false);
				if(endMark!=null)
					endMark.setVisibility(View.VISIBLE);
				return;
			}
			loadFromNetwork(nextPageMaxID, count);
		}
	}

	private void loadFromNetwork(String maxID, int count){
		cancelBackgroundRefresh();
		boolean isFirstPage=maxID==null;
		int requestDirtyGen=refreshCoordinator.getDirtyGeneration();
		currentRequest=new GetConversations(maxID, count)
				.setCallback(new SimpleCallback<HeaderPaginationList<Conversation>>(this){
					@Override
					public void onSuccess(HeaderPaginationList<Conversation> result){
						if(isFirstPage)
							refreshCoordinator.onFirstPageNetworkSucceeded(requestDirtyGen);
						if(getActivity()==null){
							refreshCoordinator.onNetworkLoadFinished(false);
							return;
						}
						nextPageMaxID=result.getNextPageMaxID();
						boolean hasMore=nextPageMaxID!=null && !result.isEmpty();
						onDataLoaded(result, hasMore);
						if(endMark!=null)
							endMark.setVisibility(hasMore ? View.GONE : View.VISIBLE);
						CacheController cache=AccountSessionManager.getInstance().getAccount(accountID).getCacheController();
						cache.putConversations(result, isFirstPage);
						UnreadConversationsStore.publishFromList(accountID, data, hasMore);
						if(refreshCoordinator.onNetworkLoadFinished(true))
							refreshFromNetwork(itemsPerPage, true);
					}

					@Override
					public void onError(ErrorResponse error){
						super.onError(error);
						refreshCoordinator.onNetworkLoadFinished(false);
					}
				})
				.exec(accountID);
	}

	private void refreshFromNetwork(int count, boolean silentOnError){
		if(backgroundRefreshing || dataLoading)
			return;
		backgroundRefreshing=true;
		int requestDirtyGen=refreshCoordinator.getDirtyGeneration();
		backgroundRefreshRequest=new GetConversations(null, count)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(HeaderPaginationList<Conversation> result){
						backgroundRefreshing=false;
						backgroundRefreshRequest=null;
						refreshCoordinator.onFirstPageNetworkSucceeded(requestDirtyGen);
						if(getActivity()==null){
							refreshCoordinator.onNetworkLoadFinished(false);
							return;
						}
						nextPageMaxID=result.getNextPageMaxID();
						boolean hasMore=nextPageMaxID!=null && !result.isEmpty();
						refreshing=true;
						onDataLoaded(result, hasMore);
						if(endMark!=null)
							endMark.setVisibility(hasMore ? View.GONE : View.VISIBLE);
						CacheController cache=AccountSessionManager.getInstance().getAccount(accountID).getCacheController();
						cache.putConversations(result, true);
						UnreadConversationsStore.publishFromList(accountID, data, hasMore);
						if(refreshCoordinator.onNetworkLoadFinished(true))
							refreshFromNetwork(itemsPerPage, true);
					}

					@Override
					public void onError(ErrorResponse error){
						backgroundRefreshing=false;
						backgroundRefreshRequest=null;
						refreshCoordinator.onNetworkLoadFinished(false);
						if(!silentOnError && getActivity()!=null)
							error.showToast(getActivity());
					}
				})
				.exec(accountID);
	}

	private boolean isLoadOrRefreshRunning(){
		return dataLoading || backgroundRefreshing;
	}

	private boolean canRefreshWithoutUpsettingUser(){
		if(data.size()<=itemsPerPage || list==null)
			return true;
		for(int i=list.getChildCount()-1;i>=0;i--){
			if(list.getChildViewHolder(list.getChildAt(i)) instanceof StatusDisplayItem.Holder<?> itemHolder){
				return RefreshCoordinator.isWithinFirstPage(data, itemHolder.getItemID(), itemsPerPage);
			}
		}
		return true;
	}

	@Override
	protected List<StatusDisplayItem> buildDisplayItems(Conversation c){
		if(c==null)
			return List.of();
		String participants=c.formatParticipantNames();
		if(TextUtils.isEmpty(participants))
			participants=getString(R.string.conversation_participants_fallback);
		String headerText=c.unread ? getString(R.string.conversation_unread_label, participants) : participants;
		ReblogOrReplyLineCustomStatusDisplayItem headerItem=new ReblogOrReplyLineCustomStatusDisplayItem(
				c.getID(),
				this,
				getActivity(),
				headerText,
				c.collectParticipantEmojis(),
				R.drawable.ic_mail_24px
		);
		headerItem.textColorAttr=c.unread ? R.attr.colorM3Primary : R.attr.colorM3OnSurfaceVariant;

		if(c.lastStatus==null){
			return List.of(
					headerItem,
					new DeletedConversationStatusDisplayItem(c.getID(), this, getActivity(), ()->confirmDeleteConversation(c.getID()))
			);
		}

		int flags=StatusDisplayItem.FLAG_NO_IN_REPLY_TO;
		if(GlobalUserPreferences.spectatorMode)
			flags|=StatusDisplayItem.FLAG_NO_FOOTER;
		if(!GlobalUserPreferences.showMediaPreview)
			flags|=StatusDisplayItem.FLAG_NO_MEDIA_PREVIEW;

		ArrayList<StatusDisplayItem> items=StatusDisplayItem.buildItems(this, getActivity(), c.lastStatus, accountID, c, knownAccounts, flags);
		items.add(0, headerItem);
		return items;
	}

	@Override
	protected void addAccountToKnown(Conversation c){
		if(c==null)
			return;
		if(c.accounts!=null){
			for(Account a:c.accounts){
				if(a!=null && a.id!=null && !knownAccounts.containsKey(a.id))
					knownAccounts.put(a.id, a);
			}
		}
		if(c.lastStatus!=null && c.lastStatus.account!=null && c.lastStatus.account.id!=null && !knownAccounts.containsKey(c.lastStatus.account.id))
			knownAccounts.put(c.lastStatus.account.id, c.lastStatus.account);
	}

	@Override
	protected Status asStatus(Conversation c){
		return c==null ? null : c.lastStatus;
	}

	@Override
	public void onItemClick(String id){
		Conversation c=getConversationByID(id);
		if(c==null)
			return;
		if(c.unread)
			markConversationAsRead(c);
		if(c.lastStatus!=null){
			navigateToStatus(c.lastStatus);
		}else if(c.accounts!=null && !c.accounts.isEmpty() && c.accounts.get(0)!=null){
			Bundle args=new Bundle();
			args.putString("account", accountID);
			args.putParcelable("profileAccount", Parcels.wrap(c.accounts.get(0)));
			Nav.go(getActivity(), ProfileFragment.class, args);
		}
	}

	@Override
	public void onItemClick(String id, boolean quote){
		Conversation c=getConversationByID(id);
		if(c==null)
			return;
		if(c.unread)
			markConversationAsRead(c);
		if(c.lastStatus!=null){
			Status target=quote && c.lastStatus.quote!=null && c.lastStatus.quote.quotedStatus!=null
					? c.lastStatus.quote.quotedStatus
					: c.lastStatus;
			navigateToStatus(target);
		}else{
			super.onItemClick(id, quote);
		}
	}

	private void markConversationAsRead(Conversation conversation){
		if(conversation==null || !conversation.unread || conversation.id==null)
			return;
		if(!markingReadIDs.add(conversation.id))
			return;
		String convID=conversation.id;
		new MarkConversationAsRead(convID)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Conversation result){
						markingReadIDs.remove(convID);
						// Server-success-only: clear local unread state and cache only after confirmation.
						Conversation current=getConversationByID(convID);
						if(current!=null){
							current.unread=false;
							conversationIndex.markRead(current);
							rebindConversation(current);
						}
						for(Conversation pre:preloadedData){
							if(convID.equals(pre.id))
								pre.unread=false;
						}
						AccountSessionManager.getInstance().getAccount(accountID).getCacheController().markConversationRead(convID);
						if(list!=null)
							list.invalidateItemDecorations();
						UnreadConversationsStore.publishFromList(accountID, data, nextPageMaxID!=null, false);
					}

					@Override
					public void onError(ErrorResponse error){
						markingReadIDs.remove(convID);
						// Leave local unread state and badge untouched on server error.
					}
				})
				.exec(accountID);
	}

	public void confirmDeleteConversation(String conversationID){
		Activity activity=getActivity();
		if(activity==null || conversationID==null)
			return;
		new M3AlertDialogBuilder(activity)
				.setTitle(R.string.delete_conversation)
				.setMessage(R.string.confirm_delete_conversation)
				.setPositiveButton(R.string.delete, (dlg, which)->deleteConversation(conversationID))
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void deleteConversation(String conversationID){
		Activity activity=getActivity();
		if(activity==null)
			return;
		new DeleteConversation(conversationID)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Void result){
						// Server-success-only: update UI, cache, and badge after server confirmation.
						Conversation conv=getConversationByID(conversationID);
						if(conv!=null)
							removeConversation(conv);
						AccountSessionManager.getInstance().getAccount(accountID).getCacheController().deleteConversation(conversationID);
						UnreadConversationsStore.publishFromList(accountID, data, nextPageMaxID!=null, false);
						Activity act=getActivity();
						if(act!=null)
							Snackbar.showMessage(act, R.string.conversation_deleted, Snackbar.DURATION_SHORT);
					}

					@Override
					public void onError(ErrorResponse error){
						Activity act=getActivity();
						if(act!=null)
							error.showToast(act);
					}
				})
				.wrapProgress(activity, R.string.deleting, false)
				.exec(accountID);
	}

	@Override
	public void onAppendItems(List<Conversation> items){
		conversationIndex.appendAll(items);
		super.onAppendItems(items);
	}

	@Override
	public void onClearItems(){
		super.onClearItems();
		conversationIndex.clear();
	}

	@Override
	protected void prependItems(List<Conversation> items, boolean notify){
		conversationIndex.prependAll(items);
		super.prependItems(items, notify);
	}

	protected Conversation getConversationByID(String id){
		return conversationIndex.get(id);
	}

	private void removeConversation(Conversation c){
		if(data.remove(c))
			conversationIndex.remove(c, data);
		preloadedData.remove(c);
		int index=-1;
		for(int i=0;i<displayItems.size();i++){
			if(c.getID().equals(displayItems.get(i).parentID)){
				index=i;
				break;
			}
		}
		if(index==-1)
			return;
		int lastIndex;
		for(lastIndex=index;lastIndex<displayItems.size();lastIndex++){
			if(!c.getID().equals(displayItems.get(lastIndex).parentID))
				break;
		}
		displayItems.subList(index, lastIndex).clear();
		adapter.notifyItemRangeRemoved(index, lastIndex-index);
		if(list!=null)
			list.invalidateItemDecorations();
	}

	private void rebindConversation(Conversation c){
		if(adapter==null)
			return;
		int i=0;
		for(StatusDisplayItem item:displayItems){
			if(c.getID().equals(item.parentID)){
				int start=i;
				for(;i<displayItems.size();i++){
					if(!c.getID().equals(displayItems.get(i).parentID))
						break;
				}
				List<StatusDisplayItem> sub=displayItems.subList(start, i);
				sub.clear();
				sub.addAll(buildDisplayItems(c));
				int oldSize=i-start, newSize=sub.size();
				if(oldSize==newSize){
					adapter.notifyItemRangeChanged(start, newSize);
				}else if(oldSize<newSize){
					adapter.notifyItemRangeChanged(start, oldSize);
					adapter.notifyItemRangeInserted(start+oldSize, newSize-oldSize);
				}else{
					adapter.notifyItemRangeChanged(start, newSize);
					adapter.notifyItemRangeRemoved(start+newSize, oldSize-newSize);
				}
				if(list!=null)
					list.invalidateItemDecorations();
				break;
			}
			i++;
		}
	}

	@Override
	public Uri getWebUri(Uri.Builder base){
		return base.path("/conversations").build();
	}

	public class EventListener{
		@Subscribe
		public void onStatusCreated(StatusCreatedEvent ev){
			if(!RefreshCoordinator.isDirectMessageForAccount(ev, accountID))
				return;
			if(refreshCoordinator.onDirectMessageCreated(loaded, isLoadOrRefreshRunning()) && getActivity()!=null){
				refreshFromNetwork(itemsPerPage, true);
			}
		}

		@Subscribe
		public void onStatusMuteChanged(StatusMuteChangedEvent ev){
			if(ev.id==null)
				return;
			CacheController cache=AccountSessionManager.getInstance().getAccount(accountID).getCacheController();
			ArrayList<Conversation> affected=new ArrayList<>();
			for(Conversation c:data){
				if(c.lastStatus!=null && ev.id.equals(c.lastStatus.id)){
					c.lastStatus.muted=ev.muted;
					affected.add(c);
				}
			}
			for(Conversation c:preloadedData){
				if(c.lastStatus!=null && ev.id.equals(c.lastStatus.id)){
					c.lastStatus.muted=ev.muted;
					cache.updateConversation(c);
				}
			}
			for(Conversation c:affected){
				cache.updateConversation(c);
				rebindConversation(c);
			}
		}

		@Subscribe
		public void onStatusUpdated(StatusUpdatedEvent ev){
			Status status=ev.status;
			if(status==null)
				return;
			CacheController cache=AccountSessionManager.getInstance().getAccount(accountID).getCacheController();
			ArrayList<Conversation> affected=new ArrayList<>();
			for(Conversation c:data){
				if(c.lastStatus!=null && status.id.equals(c.lastStatus.id)){
					c.lastStatus=status;
					affected.add(c);
				}
			}
			for(Conversation c:preloadedData){
				if(c.lastStatus!=null && status.id.equals(c.lastStatus.id))
					c.lastStatus=status;
			}
			for(Conversation c:affected){
				cache.updateConversation(c);
				rebindConversation(c);
			}
		}

		@Subscribe
		public void onStatusCountersUpdated(StatusCountersUpdatedEvent ev){
			ArrayList<Conversation> affected=new ArrayList<>();
			for(Conversation c:data){
				if(c.lastStatus!=null && ev.id.equals(c.lastStatus.id)){
					c.lastStatus.update(ev);
					affected.add(c);
				}
			}
			for(Conversation c:preloadedData){
				if(c.lastStatus!=null && ev.id.equals(c.lastStatus.id))
					c.lastStatus.update(ev);
			}
			for(Conversation c:affected)
				rebindConversation(c);
		}

		@Subscribe
		public void onPollUpdated(PollUpdatedEvent ev){
			if(!accountID.equals(ev.accountID))
				return;
			for(Conversation c:data){
				if(c.lastStatus==null)
					continue;
				Status contentStatus=c.lastStatus.getContentStatus();
				if(contentStatus.poll!=null && contentStatus.poll.id.equals(ev.poll.id))
					updatePoll(c.getID(), c.lastStatus, ev.poll);
			}
		}

		@Subscribe
		public void onStatusDeleted(StatusDeletedEvent ev){
			if(!accountID.equals(ev.accountID))
				return;
			List<Conversation> toRemove=Stream.concat(data.stream(), preloadedData.stream())
					.filter(c->c.lastStatus!=null && ev.id.equals(c.lastStatus.id))
					.collect(Collectors.toList());
			for(Conversation c:toRemove)
				removeConversation(c);
		}

		@Subscribe
		public void onRemoveAccountPosts(RemoveAccountPostsEvent ev){
			if(!accountID.equals(ev.accountID) || ev.isUnfollow)
				return;
			List<Conversation> toRemove=Stream.concat(data.stream(), preloadedData.stream())
					.filter(c->c.lastStatus!=null && c.lastStatus.account!=null && ev.postsByAccountID.equals(c.lastStatus.account.id))
					.collect(Collectors.toList());
			for(Conversation c:toRemove)
				removeConversation(c);
		}
	}

	static boolean shouldRefreshNetworkAfterCacheLoad(boolean hasCachedRows, boolean refreshing, boolean storeFresh){
		if(refreshing || !hasCachedRows)
			return true;
		return !storeFresh;
	}

	/**
	 * Pure-Java state machine coordinating visibility-aware return refreshes, deferred
	 * refreshes while a load is active, and dirty tracking for newly sent direct messages.
	 */
	static final class RefreshCoordinator{
		private boolean shown;
		private boolean directMessageDirty;
		private int dirtyGeneration;
		private boolean refreshAfterLoading;

		boolean isShown(){
			return shown;
		}

		boolean isDirectMessageDirty(){
			return directMessageDirty;
		}

		boolean isRefreshAfterLoadingQueued(){
			return refreshAfterLoading;
		}

		int getDirtyGeneration(){
			return dirtyGeneration;
		}

		boolean onShown(boolean loaded, boolean loadingOrRefreshing, boolean withinFirstPage){
			shown=true;
			if(!loaded){
				if(directMessageDirty && loadingOrRefreshing)
					refreshAfterLoading=true;
				return false;
			}
			if(!directMessageDirty && !withinFirstPage)
				return false;
			if(loadingOrRefreshing){
				refreshAfterLoading=true;
				return false;
			}
			return true;
		}

		void onHidden(){
			shown=false;
		}

		boolean onDirectMessageCreated(boolean loaded, boolean loadingOrRefreshing){
			directMessageDirty=true;
			dirtyGeneration++;
			if(!shown)
				return false;
			if(loadingOrRefreshing){
				refreshAfterLoading=true;
				return false;
			}
			return loaded;
		}

		void onFirstPageNetworkSucceeded(int requestDirtyGeneration){
			if(dirtyGeneration==requestDirtyGeneration){
				directMessageDirty=false;
				refreshAfterLoading=false;
			}
		}

		boolean onNetworkLoadFinished(boolean succeeded){
			if(!refreshAfterLoading)
				return false;
			refreshAfterLoading=false;
			return succeeded && shown;
		}

		static boolean isDirectMessageForAccount(StatusCreatedEvent ev, String accountID){
			return ev!=null
					&& ev.status!=null
					&& accountID!=null
					&& accountID.equals(ev.accountID)
					&& ev.status.visibility==StatusPrivacy.DIRECT;
		}

		static int indexOfConversation(List<Conversation> conversations, String id){
			if(conversations==null || id==null)
				return -1;
			for(int i=0;i<conversations.size();i++){
				Conversation c=conversations.get(i);
				if(c!=null && id.equals(c.getID()))
					return i;
			}
			return -1;
		}

		static boolean isWithinFirstPage(List<Conversation> conversations, String lastVisibleID, int pageSize){
			if(conversations==null || conversations.size()<=pageSize)
				return true;
			int index=indexOfConversation(conversations, lastVisibleID);
			return index<0 || index<pageSize;
		}
	}

	/**
	 * O(1) conversation-ID index and unread tracker scoped strictly to active loaded
	 * conversations ({@code data}), enabling O(1) lookups and early-exit unread decoration.
	 */
	static final class ConversationIndex{
		private final HashMap<String, Conversation> byID=new HashMap<>();
		private final HashSet<String> unreadIDs=new HashSet<>();

		@Nullable
		Conversation get(@Nullable String id){
			return id==null ? null : byID.get(id);
		}

		boolean hasUnread(){
			return !unreadIDs.isEmpty();
		}

		int unreadCount(){
			return unreadIDs.size();
		}

		void appendAll(@Nullable List<Conversation> items){
			if(items==null)
				return;
			for(int i=0; i<items.size(); i++){
				Conversation c=items.get(i);
				if(c==null)
					continue;
				String id=c.getID();
				if(id!=null && byID.putIfAbsent(id, c)==null && c.unread)
					unreadIDs.add(id);
			}
		}

		void prependAll(@Nullable List<Conversation> items){
			if(items==null)
				return;
			for(int i=items.size()-1; i>=0; i--){
				Conversation c=items.get(i);
				if(c==null)
					continue;
				String id=c.getID();
				if(id!=null){
					byID.put(id, c);
					if(c.unread)
						unreadIDs.add(id);
					else
						unreadIDs.remove(id);
				}
			}
		}

		void markRead(@Nullable Conversation c){
			if(c==null)
				return;
			String id=c.getID();
			if(id!=null && byID.get(id)==c)
				unreadIDs.remove(id);
		}

		void remove(@Nullable Conversation c, @Nullable List<Conversation> remainingData){
			if(c==null)
				return;
			String id=c.getID();
			if(id==null)
				return;
			if(byID.remove(id, c)){
				unreadIDs.remove(id);
				if(remainingData!=null){
					for(int i=0; i<remainingData.size(); i++){
						Conversation candidate=remainingData.get(i);
						if(candidate!=null && id.equals(candidate.getID())){
							byID.put(id, candidate);
							if(candidate.unread)
								unreadIDs.add(id);
							break;
						}
					}
				}
			}
		}

		void clear(){
			byID.clear();
			unreadIDs.clear();
		}

		void rebuild(@Nullable List<Conversation> data){
			clear();
			appendAll(data);
		}

		int size(){
			return byID.size();
		}
	}
}
