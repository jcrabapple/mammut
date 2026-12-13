package org.joinmastodon.android.ui.displayitems;

import android.content.Context;
import android.os.Build;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.R;

import androidx.annotation.Nullable;

/**
 * Editorial left-aligned section header for {@link org.joinmastodon.android.fragments.TopLinksFragment},
 * supporting an optional trailing count label and collapsible chevron state.
 */
public class TopLinkSectionHeaderStatusDisplayItem extends StatusDisplayItem{
	public final CharSequence title;
	@Nullable
	public final CharSequence countText;
	public final boolean collapsible;
	public final boolean collapsed;
	@Nullable
	public final Runnable onToggle;

	public TopLinkSectionHeaderStatusDisplayItem(
			String parentID,
			Callbacks callbacks,
			Context context,
			CharSequence title,
			@Nullable CharSequence countText,
			boolean collapsible,
			boolean collapsed,
			@Nullable Runnable onToggle){
		super(parentID, callbacks, context);
		this.title=title;
		this.countText=countText;
		this.collapsible=collapsible;
		this.collapsed=collapsed;
		this.onToggle=onToggle;
	}

	@Override
	public Type getType(){
		return Type.TOP_LINK_SECTION_HEADER;
	}

	public static class Holder extends StatusDisplayItem.Holder<TopLinkSectionHeaderStatusDisplayItem>{
		private final TextView title;
		private final TextView count;
		private final ImageView chevron;

		public Holder(Context context, ViewGroup parent){
			super(context, R.layout.display_item_top_link_section_header, parent);
			title=findViewById(R.id.title);
			count=findViewById(R.id.count);
			chevron=findViewById(R.id.chevron);
		}

		@Override
		public void onBind(TopLinkSectionHeaderStatusDisplayItem item){
			title.setText(item.title);
			if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.P)
				title.setAccessibilityHeading(true);
			if(!TextUtils.isEmpty(item.countText)){
				count.setVisibility(View.VISIBLE);
				count.setText(item.countText);
			}else{
				count.setVisibility(View.GONE);
			}
			if(item.collapsible){
				chevron.setVisibility(View.VISIBLE);
				chevron.setRotation(item.collapsed ? -90f : 0f);
				if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
					itemView.setStateDescription(itemView.getContext().getString(
							item.collapsed ? R.string.catch_up_state_collapsed : R.string.catch_up_state_expanded));
				}
			}else{
				chevron.setVisibility(View.GONE);
				if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R)
					itemView.setStateDescription(null);
			}
		}

		@Override
		public void onClick(){
			if(item!=null && item.collapsible && item.onToggle!=null)
				item.onToggle.run();
		}

		@Override
		public boolean isEnabled(){
			return item!=null && item.collapsible && item.onToggle!=null;
		}
	}
}
