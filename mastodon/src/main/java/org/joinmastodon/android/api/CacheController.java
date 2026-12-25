package org.joinmastodon.android.api;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.MastodonApp;
import org.joinmastodon.android.api.requests.lists.GetLists;
import org.joinmastodon.android.api.requests.notifications.GetNotificationsV1;
import org.joinmastodon.android.api.requests.notifications.GetNotificationsV2;
import org.joinmastodon.android.api.requests.timelines.GetHomeTimeline;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.CacheablePaginatedResponse;
import org.joinmastodon.android.model.Conversation;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FollowList;
import org.joinmastodon.android.model.Notification;
import org.joinmastodon.android.model.NotificationGroup;
import org.joinmastodon.android.model.NotificationType;
import org.joinmastodon.android.model.NotificationTypeFilter;
import org.joinmastodon.android.model.PaginatedResponse;
import org.joinmastodon.android.model.SearchResult;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.model.viewmodel.NotificationViewModel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.WorkerThread;

public class CacheController{
	private static final String TAG="CacheController";
	static final int DB_VERSION=6;
	private static final String MISC_KEY_NOTIFICATIONS_ALL_FILTER="notifications_all_filter";
	public static final WorkerThread databaseThread=new WorkerThread("databaseThread");
	public static final Handler uiHandler=new Handler(Looper.getMainLooper());

	private final String accountID;
	private DatabaseHelper db;
	private final Runnable databaseCloseRunnable=this::closeDatabase;
	private boolean loadingNotifications;
	private String loadingNotificationsFilterSig;
	private volatile String activeAllFilterSig;
	private final ArrayList<Callback<PaginatedResponse<List<NotificationViewModel>>>> pendingNotificationsCallbacks=new ArrayList<>();
	private List<FollowList> lists;

	private static final int POST_FLAG_GAP_AFTER=1;

	static{
		databaseThread.start();
	}

	public CacheController(String accountID){
		this.accountID=accountID;
	}

	public void getHomeTimeline(String maxID, int count, boolean forceReload, Callback<CacheablePaginatedResponse<List<Status>>> callback){
		cancelDelayedClose();
		databaseThread.postRunnable(()->{
			try{
				if(!forceReload){
					SQLiteDatabase db=getOrOpenDatabase();
					try(Cursor cursor=db.query("home_timeline", new String[]{"json", "flags"}, maxID==null ? null : "`id`<?", maxID==null ? null : new String[]{maxID}, null, null, "`time` DESC", count+"")){
						if(cursor.getCount()==count){
							ArrayList<Status> result=new ArrayList<>();
							cursor.moveToFirst();
							String newMaxID;
							do{
								Status status=MastodonAPIController.gson.fromJson(cursor.getString(0), Status.class);
								status.postprocess();
								int flags=cursor.getInt(1);
								status.hasGapAfter=((flags & POST_FLAG_GAP_AFTER)!=0);
								newMaxID=status.id;
								result.add(status);
							}while(cursor.moveToNext());
							String _newMaxID=newMaxID;
							AccountSessionManager.get(accountID).filterStatuses(result, FilterContext.HOME);
							uiHandler.post(()->callback.onSuccess(new CacheablePaginatedResponse<>(result, _newMaxID, true)));
							return;
						}
					}catch(IOException x){
						Log.w(TAG, "getHomeTimeline: corrupted status object in database", x);
					}
				}
				new GetHomeTimeline(maxID, null, count, null)
						.setCallback(new Callback<>(){
							@Override
							public void onSuccess(List<Status> result){
								ArrayList<Status> filtered=new ArrayList<>(result);
								AccountSessionManager.get(accountID).filterStatuses(filtered, FilterContext.HOME);
								callback.onSuccess(new CacheablePaginatedResponse<>(filtered, result.isEmpty() ? null : result.get(result.size()-1).id, false));
								putHomeTimeline(result, maxID==null);
							}

							@Override
							public void onError(ErrorResponse error){
								callback.onError(error);
							}
						})
						.exec(accountID);
			}catch(RuntimeException x){
				Log.w(TAG, x);
				uiHandler.post(()->callback.onError(new MastodonErrorResponse(x.getLocalizedMessage(), 500, x)));
			}finally{
				closeDelayed();
			}
		}, 0);
	}

	public void putHomeTimeline(List<Status> posts, boolean clear){
		runOnDbThread((db)->{
			db.beginTransaction();
			try{
				if(clear)
					db.delete("home_timeline", null, null);
				ContentValues values=new ContentValues(4);
				for(Status s:posts){
					values.put("id", s.id);
					values.put("json", MastodonAPIController.gson.toJson(s));
					int flags=0;
					if(s.hasGapAfter)
						flags|=POST_FLAG_GAP_AFTER;
					values.put("flags", flags);
					values.put("time", s.createdAt.getEpochSecond());
					db.insertWithOnConflict("home_timeline", null, values, SQLiteDatabase.CONFLICT_REPLACE);
				}
				db.setTransactionSuccessful();
			}finally{
				db.endTransaction();
			}
		});
	}

	private List<NotificationViewModel> makeNotificationViewModels(List<NotificationGroup> notifications, Map<String, Account> accounts, Map<String, Status> statuses){
		return notifications.stream()
				.filter(ng->ng.type!=null)
				.map(ng->{
					NotificationViewModel nvm=new NotificationViewModel();
					nvm.notification=ng;
					nvm.accounts=ng.sampleAccountIds.stream().map(accounts::get).filter(Objects::nonNull).collect(Collectors.toList());
					if(nvm.accounts.size()!=ng.sampleAccountIds.size())
						return null;
					if(ng.statusId!=null){
						nvm.status=statuses.get(ng.statusId);
						if(nvm.status==null)
							return null;
					}
					return nvm;
				})
				.filter(Objects::nonNull)
				.collect(Collectors.toList());
	}

	/**
	 * MAMMUT: audit R3 F5 — pure V1-to-view-model conversion. System notifications
	 * (severed relationships, moderation warnings) arrive without an account; they map
	 * to empty sample-account lists instead of dereferencing a null account.
	 */
	public static class V1Conversion{
		public static NotificationViewModel convert(Notification n){
			NotificationGroup group=new NotificationGroup();
			group.groupKey="converted-"+n.id;
			group.notificationsCount=1;
			group.type=n.type;
			group.mostRecentNotificationId=group.pageMaxId=group.pageMinId=n.id;
			group.latestPageNotificationAt=n.createdAt;
			group.sampleAccountIds=n.account!=null ? List.of(n.account.id) : List.of();
			group.event=n.event;
			group.moderationWarning=n.moderationWarning;
			if(n.status!=null)
				group.statusId=n.status.id;
			NotificationViewModel nvm=new NotificationViewModel();
			nvm.notification=group;
			nvm.status=n.status;
			nvm.accounts=n.account!=null ? List.of(n.account) : List.of();
			return nvm;
		}
	}

	public void getNotifications(String maxID, int count, boolean onlyMentions, boolean forceReload, Callback<PaginatedResponse<List<NotificationViewModel>>> callback){
		getNotifications(maxID, count, onlyMentions, onlyMentions ? EnumSet.of(NotificationType.MENTION) : EnumSet.allOf(NotificationType.class), forceReload, callback);
	}

	public void getNotifications(String maxID, int count, boolean onlyMentions, EnumSet<NotificationType> includeTypes, boolean forceReload, Callback<PaginatedResponse<List<NotificationViewModel>>> callback){
		final EnumSet<NotificationType> effectiveIncludeTypes=onlyMentions
				? EnumSet.of(NotificationType.MENTION)
				: (includeTypes==null || includeTypes.isEmpty() ? EnumSet.allOf(NotificationType.class) : EnumSet.copyOf(includeTypes));
		final String filterSig=onlyMentions ? null : NotificationTypeFilter.signature(effectiveIncludeTypes);
		cancelDelayedClose();
		databaseThread.postRunnable(()->{
			try{
				boolean effectiveForceReload=forceReload;
				if(!onlyMentions){
					activeAllFilterSig=filterSig;
					SQLiteDatabase db=getOrOpenDatabase();
					String storedFilterSig=loadMiscString(db, MISC_KEY_NOTIFICATIONS_ALL_FILTER);
					if(!Objects.equals(storedFilterSig, filterSig)){
						clearNotificationsAllTables(db);
						effectiveForceReload=true;
					}
				}
				if(!effectiveForceReload){
					SQLiteDatabase db=getOrOpenDatabase();
					String suffix=onlyMentions ? "mentions" : "all";
					String table="notifications_"+suffix;
					String accountsTable="notifications_accounts_"+suffix;
					String statusesTable="notifications_statuses_"+suffix;
					try(Cursor cursor=db.query(table, new String[]{"json"}, maxID==null ? null : "`max_id`<?", maxID==null ? null : new String[]{maxID}, null, null, "`time` DESC", count+"")){
						if(cursor.getCount()==count){
							ArrayList<NotificationGroup> result=new ArrayList<>();
							cursor.moveToFirst();
							String newMaxID;
							HashSet<String> needAccounts=new HashSet<>(), needStatuses=new HashSet<>();
							do{
								NotificationGroup ntf=MastodonAPIController.gson.fromJson(cursor.getString(0), NotificationGroup.class);
								ntf.postprocess();
								newMaxID=ntf.pageMinId;
								needAccounts.addAll(ntf.sampleAccountIds);
								if(ntf.statusId!=null)
									needStatuses.add(ntf.statusId);
								result.add(ntf);
							}while(cursor.moveToNext());
							String _newMaxID=newMaxID;
							List<NotificationGroup> filteredGroups=NotificationTypeFilter.filterGroups(result, effectiveIncludeTypes);
							HashMap<String, Account> accounts=new HashMap<>();
							HashMap<String, Status> statuses=new HashMap<>();
							if(!needAccounts.isEmpty()){
								try(Cursor cursor2=db.query(accountsTable, new String[]{"json"}, "`id` IN ("+String.join(", ", Collections.nCopies(needAccounts.size(), "?"))+")",
										needAccounts.toArray(new String[0]), null, null, null)){
									while(cursor2.moveToNext()){
										Account acc=MastodonAPIController.gson.fromJson(cursor2.getString(0), Account.class);
										acc.postprocess();
										accounts.put(acc.id, acc);
									}
								}
							}
							if(!needStatuses.isEmpty()){
								try(Cursor cursor2=db.query(statusesTable, new String[]{"json"}, "`id` IN ("+String.join(", ", Collections.nCopies(needStatuses.size(), "?"))+")",
										needStatuses.toArray(new String[0]), null, null, null)){
									while(cursor2.moveToNext()){
										Status s=MastodonAPIController.gson.fromJson(cursor2.getString(0), Status.class);
										s.postprocess();
										statuses.put(s.id, s);
									}
								}
							}
							List<NotificationViewModel> notifications=makeNotificationViewModels(filteredGroups, accounts, statuses);
							AccountSessionManager.get(accountID).filterStatusContainingObjects(notifications, n->n.status, FilterContext.NOTIFICATIONS);
							uiHandler.post(()->callback.onSuccess(new PaginatedResponse<>(notifications, _newMaxID)));
							return;
						}
					}catch(IOException x){
						Log.w(TAG, "getNotifications: corrupted notification object in database", x);
					}
				}

				final boolean coalesce=!onlyMentions && maxID==null;
				boolean coalescedLeader=false;
				if(coalesce){
					synchronized(pendingNotificationsCallbacks){
						if(loadingNotifications && Objects.equals(loadingNotificationsFilterSig, filterSig)){
							pendingNotificationsCallbacks.add(callback);
							return;
						}
						if(!loadingNotifications){
							loadingNotifications=true;
							loadingNotificationsFilterSig=filterSig;
							coalescedLeader=true;
						}
					}
				}
				final boolean isCoalescedLeader=coalescedLeader;
				long apiVersion;
				try{
					apiVersion=AccountSessionManager.get(accountID).getInstanceInfo().getApiVersion();
				}catch(RuntimeException x){
					if(isCoalescedLeader){
						List<Callback<PaginatedResponse<List<NotificationViewModel>>>> pending;
						synchronized(pendingNotificationsCallbacks){
							loadingNotifications=false;
							loadingNotificationsFilterSig=null;
							pending=new ArrayList<>(pendingNotificationsCallbacks);
							pendingNotificationsCallbacks.clear();
						}
						MastodonErrorResponse err=new MastodonErrorResponse(x.getLocalizedMessage(), 500, x);
						uiHandler.post(()->{
							callback.onError(err);
							for(Callback<PaginatedResponse<List<NotificationViewModel>>> cb:pending)
								cb.onError(err);
						});
					}else{
						MastodonErrorResponse err=new MastodonErrorResponse(x.getLocalizedMessage(), 500, x);
						uiHandler.post(()->callback.onError(err));
					}
					return;
				}
				if(apiVersion>=2){
					new GetNotificationsV2(maxID, count, effectiveIncludeTypes, NotificationType.getGroupableTypes())
							.setCallback(new Callback<>(){
								@Override
								public void onSuccess(GetNotificationsV2.GroupedNotificationsResults result){
									String nextMaxID=result.notificationGroups.isEmpty() ? null : result.notificationGroups.get(result.notificationGroups.size()-1).pageMinId;
									List<NotificationGroup> filteredGroups=NotificationTypeFilter.filterGroups(result.notificationGroups, effectiveIncludeTypes);
									Map<String, Account> accounts=result.accounts.stream().collect(Collectors.toMap(a->a.id, Function.identity(), (a1, a2)->a2));
									Map<String, Status> statuses=result.statuses.stream().collect(Collectors.toMap(s->s.id, Function.identity(), (s1, s2)->s2));
									List<NotificationViewModel> notifications=makeNotificationViewModels(filteredGroups, accounts, statuses);
									AccountSessionManager.get(accountID).filterStatusContainingObjects(notifications, n->n.status, FilterContext.NOTIFICATIONS);
									databaseThread.postRunnable(()->putNotifications(filteredGroups, result.accounts, result.statuses, onlyMentions, maxID==null, filterSig), 0);
									PaginatedResponse<List<NotificationViewModel>> res=new PaginatedResponse<>(notifications, nextMaxID);
									callback.onSuccess(res);
									if(isCoalescedLeader){
										List<Callback<PaginatedResponse<List<NotificationViewModel>>>> pending;
										synchronized(pendingNotificationsCallbacks){
											loadingNotifications=false;
											loadingNotificationsFilterSig=null;
											pending=new ArrayList<>(pendingNotificationsCallbacks);
											pendingNotificationsCallbacks.clear();
										}
										for(Callback<PaginatedResponse<List<NotificationViewModel>>> cb:pending){
											cb.onSuccess(res);
										}
									}
								}

								@Override
								public void onError(ErrorResponse error){
									callback.onError(error);
									if(isCoalescedLeader){
										List<Callback<PaginatedResponse<List<NotificationViewModel>>>> pending;
										synchronized(pendingNotificationsCallbacks){
											loadingNotifications=false;
											loadingNotificationsFilterSig=null;
											pending=new ArrayList<>(pendingNotificationsCallbacks);
											pendingNotificationsCallbacks.clear();
										}
										for(Callback<PaginatedResponse<List<NotificationViewModel>>> cb:pending){
											cb.onError(error);
										}
									}
								}
							})
							.exec(accountID);
				}else{
					new GetNotificationsV1(maxID, count, effectiveIncludeTypes)
							.setCallback(new Callback<>(){
								@Override
								public void onSuccess(List<Notification> result){
									String nextMaxID=result.isEmpty() ? null : result.get(result.size()-1).id;
									List<Notification> filtered=NotificationTypeFilter.filterNotifications(result, effectiveIncludeTypes);
									AccountSessionManager.get(accountID).filterStatusContainingObjects(filtered, n->n.status, FilterContext.NOTIFICATIONS);
									List<Status> statuses=filtered.stream().map(n->n.status).filter(Objects::nonNull).collect(Collectors.toList());
									List<Account> accounts=filtered.stream().map(n->n.account).filter(Objects::nonNull).collect(Collectors.toList());
									List<NotificationViewModel> converted=filtered.stream()
											.map(V1Conversion::convert)
											.collect(Collectors.toList());
									PaginatedResponse<List<NotificationViewModel>> res=new PaginatedResponse<>(converted, nextMaxID);
									callback.onSuccess(res);
									if(isCoalescedLeader){
										List<Callback<PaginatedResponse<List<NotificationViewModel>>>> pending;
										synchronized(pendingNotificationsCallbacks){
											loadingNotifications=false;
											loadingNotificationsFilterSig=null;
											pending=new ArrayList<>(pendingNotificationsCallbacks);
											pendingNotificationsCallbacks.clear();
										}
										for(Callback<PaginatedResponse<List<NotificationViewModel>>> cb:pending){
											cb.onSuccess(res);
										}
									}
									databaseThread.postRunnable(()->putNotifications(converted.stream().map(nvm->nvm.notification).collect(Collectors.toList()), accounts, statuses, onlyMentions, maxID==null, filterSig), 0);
								}

								@Override
								public void onError(ErrorResponse error){
									callback.onError(error);
									if(isCoalescedLeader){
										List<Callback<PaginatedResponse<List<NotificationViewModel>>>> pending;
										synchronized(pendingNotificationsCallbacks){
											loadingNotifications=false;
											loadingNotificationsFilterSig=null;
											pending=new ArrayList<>(pendingNotificationsCallbacks);
											pendingNotificationsCallbacks.clear();
										}
										for(Callback<PaginatedResponse<List<NotificationViewModel>>> cb:pending){
											cb.onError(error);
										}
									}
								}
							})
							.exec(accountID);
				}
			}catch(RuntimeException x){
				Log.w(TAG, x);
				uiHandler.post(()->callback.onError(new MastodonErrorResponse(x.getLocalizedMessage(), 500, x)));
			}finally{
				closeDelayed();
			}
		}, 0);
	}

	private String loadMiscString(SQLiteDatabase db, String key){
		try(Cursor cursor=db.query("misc", new String[]{"value"}, "`key`=?", new String[]{key}, null, null, null)){
			if(!cursor.moveToFirst())
				return null;
			return cursor.getString(0);
		}
	}

	private void clearNotificationsAllTables(SQLiteDatabase db){
		db.beginTransaction();
		try{
			db.delete("notifications_all", null, null);
			db.delete("notifications_accounts_all", null, null);
			db.delete("notifications_statuses_all", null, null);
			db.delete("misc", "`key`=?", new String[]{MISC_KEY_NOTIFICATIONS_ALL_FILTER});
			db.setTransactionSuccessful();
		}finally{
			db.endTransaction();
		}
	}

	private void putNotifications(List<NotificationGroup> notifications, List<Account> accounts, List<Status> statuses, boolean onlyMentions, boolean clear, String filterSig){
		runOnDbThread((db)->{
			if(!onlyMentions && !Objects.equals(activeAllFilterSig, filterSig))
				return;
			String suffix=onlyMentions ? "mentions" : "all";
			String table="notifications_"+suffix;
			String accountsTable="notifications_accounts_"+suffix;
			String statusesTable="notifications_statuses_"+suffix;
			db.beginTransaction();
			try{
				if(!onlyMentions && !clear){
					String storedSig=loadMiscString(db, MISC_KEY_NOTIFICATIONS_ALL_FILTER);
					if(!Objects.equals(storedSig, filterSig))
						return;
				}
				if(clear){
					db.delete(table, null, null);
					db.delete(accountsTable, null, null);
					db.delete(statusesTable, null, null);
				}
				ContentValues values=new ContentValues(5);
				for(NotificationGroup n:notifications){
					if(n.type==null){
						continue;
					}
					values.put("id", n.groupKey);
					values.put("json", MastodonAPIController.gson.toJson(n));
					values.put("type", n.type.ordinal());
					values.put("time", n.latestPageNotificationAt.getEpochSecond());
					values.put("max_id", n.pageMaxId);
					db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_REPLACE);
				}
				values.clear();
				for(Account acc:accounts){
					values.put("id", acc.id);
					values.put("json", MastodonAPIController.gson.toJson(acc));
					db.insertWithOnConflict(accountsTable, null, values, SQLiteDatabase.CONFLICT_REPLACE);
				}
				for(Status s:statuses){
					values.put("id", s.id);
					values.put("json", MastodonAPIController.gson.toJson(s));
					db.insertWithOnConflict(statusesTable, null, values, SQLiteDatabase.CONFLICT_REPLACE);
				}
				if(!onlyMentions && clear && filterSig!=null){
					ContentValues miscValues=new ContentValues(2);
					miscValues.put("key", MISC_KEY_NOTIFICATIONS_ALL_FILTER);
					miscValues.put("value", filterSig);
					db.insertWithOnConflict("misc", null, miscValues, SQLiteDatabase.CONFLICT_REPLACE);
				}
				db.setTransactionSuccessful();
			}finally{
				db.endTransaction();
			}
		});
	}

	public void getRecentSearches(Consumer<List<SearchResult>> callback){
		runOnDbThread((db)->{
			try(Cursor cursor=db.query("recent_searches", new String[]{"json"}, null, null, null, null, "time DESC")){
				List<SearchResult> results=new ArrayList<>();
				while(cursor.moveToNext()){
					SearchResult result=MastodonAPIController.gson.fromJson(cursor.getString(0), SearchResult.class);
					result.postprocess();
					results.add(result);
				}
				uiHandler.post(()->callback.accept(results));
			}
		});
	}

	public void putRecentSearch(SearchResult result){
		runOnDbThread((db)->{
			ContentValues values=new ContentValues(4);
			values.put("id", result.getID());
			values.put("json", MastodonAPIController.gson.toJson(result));
			values.put("time", (int)(System.currentTimeMillis()/1000));
			db.insertWithOnConflict("recent_searches", null, values, SQLiteDatabase.CONFLICT_REPLACE);
		});
	}

	public void deleteStatus(String id){
		runOnDbThread((db)->{
			db.delete("home_timeline", "`id`=?", new String[]{id});
		});
	}

	public void clearRecentSearches(){
		runOnDbThread((db)->db.delete("recent_searches", null, null));
	}

	private void closeDelayed(){
		databaseThread.postRunnable(databaseCloseRunnable, 10_000);
	}

	public void closeDatabase(){
		if(Thread.currentThread()==databaseThread){
			closeDatabaseOnDbThread();
		}else{
			databaseThread.postRunnable(this::closeDatabaseOnDbThread, 0);
		}
	}

	private void closeDatabaseOnDbThread(){
		if(db!=null){
			if(BuildConfig.DEBUG)
				Log.d(TAG, "closeDatabase");
			db.close();
			db=null;
		}
	}

	public void closeAndDeleteDatabase(){
		databaseThread.postRunnable(()->{
			cancelDelayedClose();
			closeDatabaseOnDbThread();
			MastodonApp.context.deleteDatabase(accountID+".db");
		}, 0);
	}

	private void cancelDelayedClose(){
		android.os.Handler h=databaseThread.handler;
		if(h!=null)
			h.removeCallbacks(databaseCloseRunnable);
	}

	private SQLiteDatabase getOrOpenDatabase(){
		if(db==null)
			db=new DatabaseHelper();
		return db.getWritableDatabase();
	}

	private void runOnDbThread(DatabaseRunnable r){
		runOnDbThread(r, null);
	}

	private void runOnDbThread(DatabaseRunnable r, Consumer<Exception> onError){
		databaseThread.postRunnable(()->{
			cancelDelayedClose();
			try{
				SQLiteDatabase db=getOrOpenDatabase();
				r.run(db);
			}catch(IOException | RuntimeException x){
				Log.w(TAG, x);
				if(onError!=null)
					onError.accept(x);
			}finally{
				closeDelayed();
			}
		}, 0);
	}

	public void reloadLists(Callback<List<FollowList>> callback){
		new GetLists()
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(List<FollowList> result){
						result.sort(Comparator.comparing(l->l.title));
						lists=result;
						if(callback!=null)
							callback.onSuccess(result);
						writeLists();
					}

					@Override
					public void onError(ErrorResponse error){
						if(callback!=null)
							callback.onError(error);
					}
				})
				.exec(accountID);
	}

	private List<FollowList> loadLists(SQLiteDatabase db){
		try(Cursor cursor=db.query("misc", new String[]{"value"}, "`key`=?", new String[]{"lists"}, null, null, null)){
			if(!cursor.moveToFirst())
				return null;
			return MastodonAPIController.gson.fromJson(cursor.getString(0), new TypeToken<List<FollowList>>(){}.getType());
		}
	}

	private void writeLists(){
		List<FollowList> snapshot=lists==null ? null : new ArrayList<>(lists);
		if(snapshot==null)
			return;
		runOnDbThread(db->{
			ContentValues values=new ContentValues();
			values.put("key", "lists");
			values.put("value", MastodonAPIController.gson.toJson(snapshot));
			db.insertWithOnConflict("misc", null, values, SQLiteDatabase.CONFLICT_REPLACE);
		});
	}

	public void getLists(Callback<List<FollowList>> callback){
		if(lists!=null){
			if(callback!=null)
				callback.onSuccess(lists);
			return;
		}
		runOnDbThread(db->{
			List<FollowList> loaded=loadLists(db);
			if(loaded!=null){
				uiHandler.post(()->{
					this.lists=loaded;
					if(callback!=null)
						callback.onSuccess(loaded);
				});
				return;
			}
			uiHandler.post(()->reloadLists(callback));
		}, err->uiHandler.post(()->reloadLists(callback)));
	}

	public void addList(FollowList list){
		if(lists==null)
			return;
		lists.add(list);
		lists.sort(Comparator.comparing(l->l.title));
		writeLists();
	}

	public void deleteList(String id){
		if(lists==null)
			return;
		lists.removeIf(l->l.id.equals(id));
		writeLists();
	}

	public void updateList(FollowList list){
		if(lists==null)
			return;
		for(int i=0;i<lists.size();i++){
			if(lists.get(i).id.equals(list.id)){
				lists.set(i, list);
				lists.sort(Comparator.comparing(l->l.title));
				writeLists();
				break;
			}
		}
	}

	public void getCachedConversations(Callback<List<Conversation>> callback){
		cancelDelayedClose();
		databaseThread.postRunnable(()->{
			try{
				SQLiteDatabase db=getOrOpenDatabase();
				ArrayList<Conversation> result=new ArrayList<>();
				try(Cursor cursor=db.query("conversations", new String[]{"json", "unread"}, null, null, null, null, "`time` DESC, `id` DESC")){
					while(cursor.moveToNext()){
						try{
							Conversation c=MastodonAPIController.gson.fromJson(cursor.getString(0), Conversation.class);
							if(c==null)
								continue;
							c.unread=cursor.getInt(1)!=0;
							c.postprocess();
							result.add(c);
						}catch(IOException | RuntimeException x){
							Log.w(TAG, "getCachedConversations: corrupted conversation object in database", x);
						}
					}
				}
				uiHandler.post(()->callback.onSuccess(result));
			}catch(RuntimeException x){
				Log.w(TAG, x);
				uiHandler.post(()->callback.onError(new MastodonErrorResponse(x.getLocalizedMessage(), 500, x)));
			}finally{
				closeDelayed();
			}
		}, 0);
	}

	public void putConversations(List<Conversation> conversations, boolean clear){
		List<Conversation> snapshot=conversations==null ? Collections.emptyList() : new ArrayList<>(conversations);
		runOnDbThread(db->{
			db.beginTransaction();
			try{
				if(clear)
					db.delete("conversations", null, null);
				ContentValues values=new ContentValues(4);
				for(Conversation c:snapshot){
					if(c==null || c.id==null)
						continue;
					values.put("id", c.id);
					values.put("json", MastodonAPIController.gson.toJson(c));
					values.put("unread", c.unread ? 1 : 0);
					values.put("time", ConversationsCacheHelper.sortEpochSeconds(c));
					db.insertWithOnConflict("conversations", null, values, SQLiteDatabase.CONFLICT_REPLACE);
				}
				db.setTransactionSuccessful();
			}finally{
				db.endTransaction();
			}
		});
	}

	public void updateConversation(Conversation conversation){
		if(conversation==null || conversation.id==null)
			return;
		putConversations(Collections.singletonList(conversation), false);
	}

	public void markConversationRead(String conversationID){
		if(conversationID==null)
			return;
		runOnDbThread(db->{
			db.beginTransaction();
			try{
				String existingJson=null;
				try(Cursor cursor=db.query("conversations", new String[]{"json"}, "`id`=?", new String[]{conversationID}, null, null, null)){
					if(cursor.moveToFirst())
						existingJson=cursor.getString(0);
				}
				ContentValues values=new ContentValues(2);
				values.put("unread", 0);
				if(existingJson!=null){
					values.put("json", ConversationsCacheHelper.markJsonUnreadFalse(existingJson));
				}
				db.update("conversations", values, "`id`=?", new String[]{conversationID});
				db.setTransactionSuccessful();
			}finally{
				db.endTransaction();
			}
		});
	}

	public void deleteConversation(String conversationID){
		if(conversationID==null)
			return;
		runOnDbThread(db->db.delete("conversations", "`id`=?", new String[]{conversationID}));
	}

	public void getUnreadConversationsCount(Consumer<Integer> callback){
		runOnDbThread(db->{
			int count=0;
			try(Cursor cursor=db.rawQuery("SELECT COUNT(*) FROM `conversations` WHERE `unread`!=0", null)){
				if(cursor.moveToFirst())
					count=cursor.getInt(0);
			}
			int finalCount=count;
			uiHandler.post(()->callback.accept(finalCount));
		}, err->uiHandler.post(()->callback.accept(0)));
	}

	/**
	 * Pure-Java helpers for conversations caching so schema and unread-mutation logic
	 * remain unit-testable on the JVM without Android SQLite.
	 */
	public static final class ConversationsCacheHelper{
		public static final String CREATE_CONVERSATIONS_TABLE_SQL="""
						CREATE TABLE `conversations` (
							`id` VARCHAR(25) NOT NULL PRIMARY KEY,
							`json` TEXT NOT NULL,
							`unread` INTEGER NOT NULL DEFAULT 0,
							`time` INTEGER NOT NULL
						)""";

		private ConversationsCacheHelper(){}

		public static long sortEpochSeconds(Conversation c){
			return c==null ? 0L : c.getSortEpochSeconds();
		}

		public static int countUnread(List<Conversation> conversations){
			if(conversations==null || conversations.isEmpty())
				return 0;
			int count=0;
			for(Conversation c:conversations){
				if(c!=null && c.unread)
					count++;
			}
			return count;
		}

		public static String markJsonUnreadFalse(String json){
			if(json==null)
				return null;
			return json.replace("\"unread\":true", "\"unread\":false");
		}
	}

	private class DatabaseHelper extends SQLiteOpenHelper{

		public DatabaseHelper(){
			super(MastodonApp.context, accountID+".db", null, DB_VERSION);
		}

		@Override
		public void onCreate(SQLiteDatabase db){
			db.execSQL("""
						CREATE TABLE `home_timeline` (
							`id` VARCHAR(25) NOT NULL PRIMARY KEY,
							`json` TEXT NOT NULL,
							`flags` INTEGER NOT NULL DEFAULT 0,
							`time` INTEGER NOT NULL
						)""");
			createNotificationsTables(db, "all");
			createNotificationsTables(db, "mentions");
			createRecentSearchesTable(db);
			createMiscTable(db);
			createConversationsTable(db);
		}

		@Override
		public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion){
			if(oldVersion<2){
				createRecentSearchesTable(db);
			}
			if(oldVersion<3){
				addTimeColumns(db);
			}
			if(oldVersion<5){
				createMiscTable(db);
				db.execSQL("DROP TABLE `notifications_all`");
				db.execSQL("DROP TABLE `notifications_mentions`");
				createNotificationsTables(db, "all");
				createNotificationsTables(db, "mentions");
			}
			if(oldVersion<6){
				createConversationsTable(db);
			}
		}

		private void createConversationsTable(SQLiteDatabase db){
			db.execSQL(ConversationsCacheHelper.CREATE_CONVERSATIONS_TABLE_SQL);
		}

		private void createRecentSearchesTable(SQLiteDatabase db){
			db.execSQL("""
						CREATE TABLE `recent_searches` (
							`id` VARCHAR(50) NOT NULL PRIMARY KEY,
							`json` TEXT NOT NULL,
							`time` INTEGER NOT NULL
						)""");
		}

		private void addTimeColumns(SQLiteDatabase db){
			db.execSQL("DELETE FROM `home_timeline`");
			db.execSQL("DELETE FROM `notifications_all`");
			db.execSQL("DELETE FROM `notifications_mentions`");
			db.execSQL("ALTER TABLE `home_timeline` ADD `time` INTEGER NOT NULL DEFAULT 0");
			db.execSQL("ALTER TABLE `notifications_all` ADD `time` INTEGER NOT NULL DEFAULT 0");
			db.execSQL("ALTER TABLE `notifications_mentions` ADD `time` INTEGER NOT NULL DEFAULT 0");
		}

		private void createMiscTable(SQLiteDatabase db){
			db.execSQL("""
						CREATE TABLE `misc` (
							`key` TEXT NOT NULL PRIMARY KEY,
							`value` TEXT
						)""");
		}

		private void createNotificationsTables(SQLiteDatabase db, String suffix){
			db.execSQL("CREATE TABLE `notifications_"+suffix+"` ("+
							"""
							`id` VARCHAR(100) NOT NULL PRIMARY KEY,
							`json` TEXT NOT NULL,
							`flags` INTEGER NOT NULL DEFAULT 0,
							`type` INTEGER NOT NULL,
							`time` INTEGER NOT NULL,
							`max_id` VARCHAR(25) NOT NULL
						)""");
			db.execSQL("CREATE INDEX `notifications_"+suffix+"_max_id` ON `notifications_"+suffix+"`(`max_id`)");
			db.execSQL("CREATE TABLE `notifications_accounts_"+suffix+"` ("+
					"""
					`id` VARCHAR(25) NOT NULL PRIMARY KEY,
					`json` TEXT NOT NULL
				)""");
			db.execSQL("CREATE TABLE `notifications_statuses_"+suffix+"` ("+
					"""
					`id` VARCHAR(25) NOT NULL PRIMARY KEY,
					`json` TEXT NOT NULL
				)""");
		}
	}
}
