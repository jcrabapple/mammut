package org.joinmastodon.android.ui.displayitems;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.view.ViewGroup;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.model.Status;

import java.time.Instant;

import me.grishka.appkit.utils.V;

public class CompactHeaderStatusDisplayItem extends BaseHeaderStatusDisplayItem{
	public CompactHeaderStatusDisplayItem(String parentID, Account user, Instant createdAt, Callbacks callbacks, Context context, String accountID, Status status){
		super(parentID, user, createdAt, callbacks, context, accountID, status);
	}

	@Override
	public Type getType(){
		return Type.HEADER_COMPACT;
	}

	public static class Holder extends BaseHeaderStatusDisplayItem.Holder<CompactHeaderStatusDisplayItem>{
		public Holder(Activity activity, ViewGroup parent){
			super(activity, R.layout.display_item_header_compact, parent, 8);
		}

		@SuppressLint("SetTextI18n")
		@Override
		public void onBind(CompactHeaderStatusDisplayItem item){
			super.onBind(item);
			String time=formatTimestamp(item);
			timeAndUsername.setText(time+" · @"+item.user.acct);
			itemView.setPaddingRelative(V.dp(item.fullWidth ? 0 : 48), 0, 0, 0);
			int endMargin=V.dp(item.isQuote ? 40 : 16);
			ViewGroup.MarginLayoutParams nameLp=(ViewGroup.MarginLayoutParams) name.getLayoutParams();
			if(nameLp.getMarginEnd()!=endMargin){
				nameLp.setMarginEnd(endMargin);
				name.setLayoutParams(nameLp);
			}
			ViewGroup.MarginLayoutParams timeLp=(ViewGroup.MarginLayoutParams) timeAndUsername.getLayoutParams();
			if(timeLp.getMarginEnd()!=endMargin){
				timeLp.setMarginEnd(endMargin);
				timeAndUsername.setLayoutParams(timeLp);
			}
		}
	}
}
