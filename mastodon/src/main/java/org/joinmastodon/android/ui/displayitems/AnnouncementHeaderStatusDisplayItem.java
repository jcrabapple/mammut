package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Announcement;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.time.Instant;
import java.util.function.Consumer;

import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

public class AnnouncementHeaderStatusDisplayItem extends StatusDisplayItem{
	public final Announcement announcement;
	public final String instanceTitle;
	@Nullable
	public final String avatarUrl;
	@Nullable
	public final Instant timestamp;
	@Nullable
	private final ImageLoaderRequest avaRequest;
	private final Consumer<Announcement> onMarkAsRead;
	public boolean dismissing;

	public AnnouncementHeaderStatusDisplayItem(
			Announcement announcement,
			String instanceTitle,
			@Nullable String avatarUrl,
			Callbacks callbacks,
			Context context,
			Consumer<Announcement> onMarkAsRead){
		super(announcement.id, callbacks, context);
		this.announcement=announcement;
		this.instanceTitle=instanceTitle;
		this.avatarUrl=avatarUrl;
		this.timestamp=resolveTimestamp(announcement);
		this.avaRequest=(avatarUrl!=null && !avatarUrl.isEmpty())
				? new UrlImageLoaderRequest(avatarUrl, V.dp(50), V.dp(50))
				: null;
		this.onMarkAsRead=onMarkAsRead;
		this.fullWidth=true;
	}

	public static String resolveInstanceTitle(@Nullable Instance instance, @Nullable String domain){
		if(instance!=null && instance.title!=null && !instance.title.isEmpty())
			return instance.title;
		return domain!=null ? domain : "";
	}

	@Nullable
	public static String resolveAvatarUrl(@Nullable Instance instance){
		if(instance==null)
			return null;
		String url=instance.getThumbnailURL();
		return (url!=null && !url.isEmpty()) ? url : null;
	}

	@Nullable
	public static Instant resolveTimestamp(@Nullable Announcement announcement){
		if(announcement==null)
			return null;
		if(announcement.publishedAt!=null)
			return announcement.publishedAt;
		if(announcement.startsAt!=null)
			return announcement.startsAt;
		return announcement.updatedAt;
	}

	@Override
	public Type getType(){
		return Type.ANNOUNCEMENT_HEADER;
	}

	@Override
	public int getImageCount(){
		return avaRequest!=null ? 1 : 0;
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		return index==0 ? avaRequest : null;
	}

	public static class Holder extends StatusDisplayItem.Holder<AnnouncementHeaderStatusDisplayItem> implements ImageLoaderViewHolder{
		private final ImageView avatar;
		private final TextView name;
		private final TextView time;
		private final Button markAsReadBtn;

		public Holder(Activity activity, ViewGroup parent){
			super(activity, R.layout.display_item_announcement_header, parent);
			avatar=findViewById(R.id.avatar);
			name=findViewById(R.id.name);
			time=findViewById(R.id.time);
			markAsReadBtn=findViewById(R.id.mark_as_read_btn);
			avatar.setOutlineProvider(OutlineProviders.roundedRect(10));
			avatar.setClipToOutline(true);
			markAsReadBtn.setOnClickListener(v->{
				if(item!=null && item.onMarkAsRead!=null && !item.announcement.read && !item.dismissing){
					item.onMarkAsRead.accept(item.announcement);
				}
			});
		}

		@Override
		public void onBind(AnnouncementHeaderStatusDisplayItem item){
			name.setText(item.instanceTitle);
			if(item.timestamp!=null){
				time.setVisibility(View.VISIBLE);
				time.setText(UiUtils.formatRelativeTimestamp(itemView.getContext(), item.timestamp));
			}else{
				time.setVisibility(View.GONE);
			}
			if(item.announcement.read){
				markAsReadBtn.setVisibility(View.GONE);
			}else{
				markAsReadBtn.setVisibility(View.VISIBLE);
				markAsReadBtn.setEnabled(!item.dismissing);
			}
			if(item.avaRequest==null){
				applyFallbackAvatar(item);
			}
		}

		private void applyFallbackAvatar(AnnouncementHeaderStatusDisplayItem item){
			Context ctx=itemView.getContext();
			boolean unread=item!=null && !item.announcement.read;
			int bgAttr=unread ? R.attr.colorM3PrimaryContainer : R.attr.colorM3SurfaceVariant;
			int fgAttr=unread ? R.attr.colorM3OnPrimaryContainer : R.attr.colorM3OnSurfaceVariant;
			int pad=V.dp(8);
			avatar.setPadding(pad, pad, pad, pad);
			avatar.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
			avatar.setBackgroundColor(UiUtils.getThemeColor(ctx, bgAttr));
			avatar.setImageResource(unread ? R.drawable.ic_fluent_megaphone_24_filled : R.drawable.ic_fluent_megaphone_24_regular);
			avatar.setImageTintList(ColorStateList.valueOf(UiUtils.getThemeColor(ctx, fgAttr)));
		}

		@Override
		public void setImage(int index, Drawable image){
			if(index!=0)
				return;
			if(image==null){
				applyFallbackAvatar(item);
				return;
			}
			avatar.setPadding(0, 0, 0, 0);
			avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
			avatar.setBackground(null);
			avatar.setImageTintList(null);
			avatar.setImageDrawable(image);
			if(image instanceof Animatable animatable)
				animatable.start();
		}

		@Override
		public void clearImage(int index){
			if(index==0)
				applyFallbackAvatar(item);
		}

		@Override
		public boolean isEnabled(){
			return false;
		}
	}
}
