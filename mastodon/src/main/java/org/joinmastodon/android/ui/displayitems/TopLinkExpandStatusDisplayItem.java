package org.joinmastodon.android.ui.displayitems;

import android.content.Context;
import android.os.Build;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.R;

/**
 * Expand/collapse toggle row at the bottom of a Top Links card when more than
 * two commentary posts share that link.
 */
public class TopLinkExpandStatusDisplayItem extends StatusDisplayItem{
	public final CharSequence label;
	public final boolean expanded;
	public final Runnable onToggle;

	public TopLinkExpandStatusDisplayItem(String parentID, Callbacks callbacks, Context context, CharSequence label, boolean expanded, Runnable onToggle){
		super(parentID, callbacks, context);
		this.label=label;
		this.expanded=expanded;
		this.onToggle=onToggle;
	}

	@Override
	public Type getType(){
		return Type.TOP_LINK_EXPAND;
	}

	public static class Holder extends StatusDisplayItem.Holder<TopLinkExpandStatusDisplayItem>{
		private final TextView label;
		private final ImageView chevron;

		public Holder(Context context, ViewGroup parent){
			super(context, R.layout.display_item_top_link_expand, parent);
			label=findViewById(R.id.label);
			chevron=findViewById(R.id.chevron);
		}

		@Override
		public void onBind(TopLinkExpandStatusDisplayItem item){
			label.setText(item.label);
			chevron.setRotation(item.expanded ? 180f : 0f);
			if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
				itemView.setStateDescription(itemView.getContext().getString(
						item.expanded ? R.string.catch_up_state_expanded : R.string.catch_up_state_collapsed));
			}
		}

		@Override
		public void onClick(){
			if(item!=null && item.onToggle!=null)
				item.onToggle.run();
		}

		@Override
		public boolean isEnabled(){
			return item!=null && item.onToggle!=null;
		}
	}
}
