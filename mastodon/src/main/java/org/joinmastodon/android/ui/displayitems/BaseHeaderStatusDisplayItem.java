package org.joinmastodon.android.ui.displayitems;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.fragments.ProfileFragment;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Status;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.text.HtmlParser;
import org.joinmastodon.android.ui.utils.CustomEmojiHelper;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.parceler.Parcels;

import java.time.Instant;

import androidx.annotation.LayoutRes;
import me.grishka.appkit.Nav;
import me.grishka.appkit.imageloader.ImageLoaderViewHolder;
import me.grishka.appkit.imageloader.requests.ImageLoaderRequest;
import me.grishka.appkit.imageloader.requests.UrlImageLoaderRequest;
import me.grishka.appkit.utils.V;

abstract class BaseHeaderStatusDisplayItem extends StatusDisplayItem{
	final Account user;
	final Instant createdAt;
	private final ImageLoaderRequest avaRequest;
	final String accountID;
	final CustomEmojiHelper emojiHelper=new CustomEmojiHelper();
	final SpannableStringBuilder parsedName;
	public final Status status;

	BaseHeaderStatusDisplayItem(String parentID, Account user, Instant createdAt, Callbacks callbacks, Context context, String accountID, Status status){
		super(parentID, callbacks, context);
		this.user=user;
		this.createdAt=createdAt;
		avaRequest=new UrlImageLoaderRequest(resolveAvatarUrl(user, GlobalUserPreferences.playGifs), V.dp(50), V.dp(50));
		this.accountID=accountID;
		parsedName=new SpannableStringBuilder(user.displayName);
		this.status=status;
		if(GlobalUserPreferences.customEmojiInNames)
			HtmlParser.parseCustomEmoji(parsedName, user.emojis);
		emojiHelper.setText(parsedName);
	}

	static String resolveAvatarUrl(Account user, boolean playGifs){
		return playGifs ? user.avatar : user.avatarStatic;
	}

	static boolean isEditedTimestamp(Status status){
		return status!=null && status.editedAt!=null;
	}

	static Instant resolveDisplayTimestamp(Status status, Instant createdAt){
		return isEditedTimestamp(status) ? status.editedAt : createdAt;
	}

	@Override
	public int getImageCount(){
		return 1+emojiHelper.getImageCount();
	}

	@Override
	public ImageLoaderRequest getImageRequest(int index){
		if(index>0){
			return emojiHelper.getImageRequest(index-1);
		}
		return avaRequest;
	}

	static abstract class Holder<T extends BaseHeaderStatusDisplayItem> extends StatusDisplayItem.Holder<T> implements ImageLoaderViewHolder{
		protected final TextView name, timeAndUsername;
		protected final ImageView avatar;
		protected final View clickableThing;

		protected Holder(Activity activity, @LayoutRes int layout, ViewGroup parent, int avatarCornerRadiusDp){
			super(activity, layout, parent);
			name=findViewById(R.id.name);
			timeAndUsername=findViewById(R.id.time_and_username);
			avatar=findViewById(R.id.avatar);
			clickableThing=findViewById(R.id.clickable_thing);
			if(clickableThing!=null)
				clickableThing.setOnClickListener(this::onAvaClick);
			avatar.setOutlineProvider(OutlineProviders.roundedRect(avatarCornerRadiusDp));
			avatar.setClipToOutline(true);
		}

		@Override
		public void onBind(T item){
			name.setText(item.parsedName);
			if(clickableThing!=null){
				clickableThing.setContentDescription(item.context.getString(R.string.avatar_description, item.user.acct));
			}
		}

		protected String formatTimestamp(T item){
			Instant timestamp=resolveDisplayTimestamp(item.status, item.createdAt);
			String relativeTime=UiUtils.formatRelativeTimestamp(itemView.getContext(), timestamp);
			if(isEditedTimestamp(item.status))
				return item.context.getString(R.string.edited_timestamp, relativeTime);
			return relativeTime;
		}

		@Override
		public void setImage(int index, Drawable drawable){
			if(index>0){
				item.emojiHelper.setImageDrawable(index-1, drawable);
				name.invalidate();
			}else{
				avatar.setImageDrawable(drawable);
			}
			if(drawable instanceof Animatable)
				((Animatable) drawable).start();
		}

		@Override
		public void clearImage(int index){
			if(index==0){
				avatar.setImageResource(R.drawable.image_placeholder);
				return;
			}
			setImage(index, null);
		}

		private void onAvaClick(View v){
			Bundle args=new Bundle();
			args.putString("account", item.accountID);
			args.putParcelable("profileAccount", Parcels.wrap(item.user));
			Nav.go((Activity) item.context, ProfileFragment.class, args);
		}
	}
}
