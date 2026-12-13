package org.joinmastodon.android.ui.displayitems;

import android.content.Context;
import android.view.ViewGroup;

import org.joinmastodon.android.R;

/**
 * Subtle inset hairline divider separating stacked commentary posts inside a single Top Links card.
 */
public class TopLinkDividerStatusDisplayItem extends StatusDisplayItem{
	public TopLinkDividerStatusDisplayItem(String parentID, Callbacks callbacks, Context context){
		super(parentID, callbacks, context);
	}

	@Override
	public Type getType(){
		return Type.TOP_LINK_DIVIDER;
	}

	public static class Holder extends StatusDisplayItem.Holder<TopLinkDividerStatusDisplayItem>{
		public Holder(Context context, ViewGroup parent){
			super(context, R.layout.display_item_top_link_divider, parent);
		}

		@Override
		public void onBind(TopLinkDividerStatusDisplayItem item){}

		@Override
		public boolean isEnabled(){
			return false;
		}
	}
}
