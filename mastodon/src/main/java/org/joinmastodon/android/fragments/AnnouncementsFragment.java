package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.announcements.DismissAnnouncement;
import org.joinmastodon.android.api.requests.announcements.GetAnnouncements;
import org.joinmastodon.android.api.session.AccountSession;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.model.Announcement;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.displayitems.AnnouncementHeaderStatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.StatusDisplayItem;
import org.joinmastodon.android.ui.displayitems.TextStatusDisplayItem;
import org.joinmastodon.android.ui.text.HtmlParser;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.api.SimpleCallback;
import me.grishka.appkit.utils.V;

public class AnnouncementsFragment extends BaseStatusListFragment<Announcement> {
	private Instance instance;
	private AccountSession session;
	private List<String> unreadIDs = null;

	@Override
	public void onAttach(Activity activity){
		super.onAttach(activity);
		setTitle(R.string.sk_announcements);
		session = AccountSessionManager.getInstance().getAccount(accountID);
		instance = session != null ? AccountSessionManager.getInstance().getInstanceInfo(session.domain) : null;
		loadData();
	}

	@Override
	public void onViewCreated(View view, Bundle savedInstanceState){
		super.onViewCreated(view, savedInstanceState);
		list.addItemDecoration(new AnnouncementItemDecoration());
	}

	@Override
	protected boolean supportsPostSeparation(){
		return false;
	}

	@Override
	public boolean isItemEnabled(StatusDisplayItem item){
		return false;
	}

	@Override
	protected List<StatusDisplayItem> buildDisplayItems(Announcement a) {
		if(a == null || TextUtils.isEmpty(a.content)) return List.of();
		String domain = session != null ? session.domain : "";
		String instanceTitle = AnnouncementHeaderStatusDisplayItem.resolveInstanceTitle(instance, domain);
		String avatarUrl = AnnouncementHeaderStatusDisplayItem.resolveAvatarUrl(instance);
		Status fakeStatus = a.toStatus();

		TextStatusDisplayItem textItem = new TextStatusDisplayItem(
				a.id,
				HtmlParser.parse(
						a.content,
						a.emojis != null ? a.emojis : Collections.emptyList(),
						a.mentions != null ? a.mentions : Collections.emptyList(),
						a.tags != null ? a.tags : Collections.emptyList(),
						accountID,
						fakeStatus,
						getContext()),
				this,
				getContext(),
				fakeStatus,
				accountID);
		textItem.textSelectable = true;
		textItem.fullWidth = true;

		List<StatusDisplayItem> items = new ArrayList<>(2);
		items.add(new AnnouncementHeaderStatusDisplayItem(a, instanceTitle, avatarUrl, this, getContext(), this::onMarkAsReadClick));
		items.add(textItem);
		return items;
	}

	private void onMarkAsReadClick(Announcement announcement){
		if(announcement == null || announcement.read)
			return;
		AnnouncementHeaderStatusDisplayItem header = findHeaderItem(announcement.id);
		if(header != null && header.dismissing)
			return;
		if(header != null){
			header.dismissing = true;
			notifyHeaderChanged(announcement.id);
		}
		new DismissAnnouncement(announcement.id)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Object result){
						if(getActivity() == null)
							return;
						announcement.read = true;
						AnnouncementHeaderStatusDisplayItem currentHeader = findHeaderItem(announcement.id);
						if(currentHeader != null){
							currentHeader.dismissing = false;
						}
						onMarkAsRead(announcement.id);
						notifyHeaderChanged(announcement.id);
						if(list != null)
							list.invalidateItemDecorations();
					}

					@Override
					public void onError(ErrorResponse error){
						if(getActivity() == null)
							return;
						AnnouncementHeaderStatusDisplayItem currentHeader = findHeaderItem(announcement.id);
						if(currentHeader != null){
							currentHeader.dismissing = false;
						}
						notifyHeaderChanged(announcement.id);
						error.showToast(getActivity());
					}
				})
				.exec(accountID);
	}

	@Nullable
	private AnnouncementHeaderStatusDisplayItem findHeaderItem(String id){
		for(StatusDisplayItem item : displayItems){
			if(item instanceof AnnouncementHeaderStatusDisplayItem header && Objects.equals(header.parentID, id)){
				return header;
			}
		}
		return null;
	}

	private void notifyHeaderChanged(String id){
		if(adapter == null)
			return;
		for(int i = 0; i < displayItems.size(); i++){
			StatusDisplayItem item = displayItems.get(i);
			if(item instanceof AnnouncementHeaderStatusDisplayItem && Objects.equals(item.parentID, id)){
				adapter.notifyItemChanged(i);
				return;
			}
		}
	}

	public void onMarkAsRead(String id) {
		if (removeUnreadId(unreadIDs, id)) {
			setResult(true, null);
		}
	}

	public static List<Announcement> sortAnnouncementsUnreadFirst(@Nullable List<Announcement> announcements){
		if(announcements == null || announcements.isEmpty())
			return new ArrayList<>();
		List<Announcement> ordered = new ArrayList<>(announcements.size());
		for(Announcement a : announcements){
			if(a != null && !a.read)
				ordered.add(a);
		}
		for(Announcement a : announcements){
			if(a != null && a.read)
				ordered.add(a);
		}
		return ordered;
	}

	public static List<String> collectUnreadIds(@Nullable List<Announcement> announcements){
		List<String> ids = new ArrayList<>();
		if(announcements == null)
			return ids;
		for(Announcement a : announcements){
			if(a != null && !a.read && a.id != null)
				ids.add(a.id);
		}
		return ids;
	}

	public static boolean removeUnreadId(@Nullable List<String> unreadIds, @Nullable String id){
		if(unreadIds == null || id == null)
			return false;
		unreadIds.remove(id);
		return unreadIds.isEmpty();
	}

	@Override
	protected void addAccountToKnown(Announcement s) {}

	@Override
	public void onItemClick(String id) {}

	@Override
	protected void doLoadData(int offset, int count){
		currentRequest=new GetAnnouncements(true)
				.setCallback(new SimpleCallback<>(this){
					@Override
					public void onSuccess(List<Announcement> result){
						if(getActivity()==null) return;

						List<Announcement> data = sortAnnouncementsUnreadFirst(result);
						List<String> unread = collectUnreadIds(data);
						if (unread.isEmpty()) {
							unreadIDs = null;
							setResult(true, null);
						} else {
							unreadIDs = unread;
						}
						onDataLoaded(data, false);
					}
				})
				.exec(accountID);
	}

	@Override
	protected Status asStatus(Announcement announcement) {
		return announcement.toStatus();
	}

	@Override
	public Uri getWebUri(Uri.Builder base) {
		return isInstanceAkkoma() ? base.path("/announcements").build() : null;
	}

	private boolean isUnread(String parentID){
		if(parentID == null || unreadIDs == null)
			return false;
		return unreadIDs.contains(parentID);
	}

	private class AnnouncementItemDecoration extends RecyclerView.ItemDecoration{
		private final Paint unreadBgPaint = new Paint();
		private final Paint dividerPaint = new Paint();

		AnnouncementItemDecoration(){
			Activity activity = getActivity();
			if(activity != null){
				unreadBgPaint.setStyle(Paint.Style.FILL);
				unreadBgPaint.setColor(UiUtils.alphaBlendThemeColors(activity, R.attr.colorM3Surface, R.attr.colorM3Primary, 0.06f));
				dividerPaint.setStyle(Paint.Style.STROKE);
				dividerPaint.setColor(UiUtils.getThemeColor(activity, R.attr.colorM3OutlineVariant));
				dividerPaint.setStrokeWidth(Math.max(1, V.dp(1)));
			}
		}

		@Override
		public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state){
			int childCount = parent.getChildCount();
			for(int i = 0; i < childCount; i++){
				View child = parent.getChildAt(i);
				RecyclerView.ViewHolder holder = parent.getChildViewHolder(child);
				if(holder instanceof StatusDisplayItem.Holder<?> sdiHolder && isUnread(sdiHolder.getItemID())){
					float top = child.getTop() + child.getTranslationY();
					float bottom = child.getBottom() + child.getTranslationY();
					c.drawRect(0, top, parent.getWidth(), bottom, unreadBgPaint);
				}
			}
			for(int i = 0; i < childCount - 1; i++){
				View child = parent.getChildAt(i);
				View next = parent.getChildAt(i + 1);
				RecyclerView.ViewHolder holder = parent.getChildViewHolder(child);
				RecyclerView.ViewHolder nextHolder = parent.getChildViewHolder(next);
				if(holder instanceof StatusDisplayItem.Holder<?> curr && nextHolder instanceof StatusDisplayItem.Holder<?> sibling){
					if(!Objects.equals(curr.getItemID(), sibling.getItemID())){
						float y = child.getBottom() + child.getTranslationY() - dividerPaint.getStrokeWidth() / 2f;
						c.drawLine(0, y, parent.getWidth(), y, dividerPaint);
					}
				}
			}
		}
	}
}
