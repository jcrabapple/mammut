package org.joinmastodon.android.ui;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

public class StickyHeadersOverlay{
	private static final String TAG="StickyHeadersOverlay";

	private FrameLayout headerWrapper;
	private Context context;
	private RecyclerView parent;
	private RecyclerView.ViewHolder currentHeaderHolder;
	private int headerViewType;

	public StickyHeadersOverlay(Context context, int headerViewType){
		this.context=context;
		this.headerViewType=headerViewType;
		headerWrapper=new FrameLayout(context);
	}

	public void install(RecyclerView parent){
		if(this.parent!=null)
			throw new IllegalStateException();
		this.parent=parent;
		parent.getViewTreeObserver().addOnPreDrawListener(()->{
			if(parent.getWidth()!=headerWrapper.getWidth() || parent.getHeight()!=headerWrapper.getHeight()){
				headerWrapper.measure(parent.getWidth() | View.MeasureSpec.EXACTLY, parent.getHeight() | View.MeasureSpec.EXACTLY);
				headerWrapper.layout(0, 0, parent.getWidth(), parent.getHeight());
			}
			return true;
		});
		parent.getOverlay().add(headerWrapper);

		parent.addOnScrollListener(new RecyclerView.OnScrollListener(){
			@Override
			public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy){
				RecyclerView.Adapter<RecyclerView.ViewHolder> adapter=parent.getAdapter();
				if(adapter==null || adapter.getItemCount()==0 || parent.getChildCount()==0){
					if(currentHeaderHolder!=null)
						currentHeaderHolder.itemView.setVisibility(View.GONE);
					return;
				}
				View firstChild=parent.getChildAt(0);
				int firstVisiblePos=parent.getChildAdapterPosition(firstChild);
				if(firstVisiblePos==RecyclerView.NO_POSITION)
					return;
				// Go backwards from the first visible position to find the previous header.
				// Query getItemViewType before createViewHolder so MergeRecyclerAdapter populates its viewTypeMapping.
				int headerPos=-1;
				for(int i=firstVisiblePos;i>=0;i--){
					if(adapter.getItemViewType(i)==headerViewType){
						headerPos=i;
						break;
					}
				}
				if(headerPos==-1){
					if(currentHeaderHolder!=null)
						currentHeaderHolder.itemView.setVisibility(View.GONE);
					return;
				}
				if(currentHeaderHolder==null){
					currentHeaderHolder=adapter.createViewHolder(parent, headerViewType);
					headerWrapper.addView(currentHeaderHolder.itemView);
				}
				currentHeaderHolder.itemView.setVisibility(View.VISIBLE);
				if(currentHeaderHolder.getAbsoluteAdapterPosition()!=headerPos){
					adapter.bindViewHolder(currentHeaderHolder, headerPos);
				}
				if(currentHeaderHolder instanceof HeaderViewHolder hvh){
					hvh.setStickyFactor(firstVisiblePos==0 && firstChild.getTop()==0 ? 0 : 1);
				}
				// Now go forward and find the next header view to possibly offset the current one
				for(int i=firstVisiblePos+1;i<adapter.getItemCount();i++){
					if(adapter.getItemViewType(i)==headerViewType){
						RecyclerView.ViewHolder holder=parent.findViewHolderForAdapterPosition(i);
						if(holder!=null){
							float factor;
							if(holder.itemView.getTop()<currentHeaderHolder.itemView.getBottom()){
								currentHeaderHolder.itemView.setTranslationY(holder.itemView.getTop()-currentHeaderHolder.itemView.getBottom());
								factor=1f-holder.itemView.getTop()/(float)currentHeaderHolder.itemView.getBottom();
							}else{
								currentHeaderHolder.itemView.setTranslationY(0);
								factor=0;
							}
							if(holder instanceof HeaderViewHolder hvh)
								hvh.setStickyFactor(factor);
						}
						break;
					}
				}
			}
		});
	}

	public interface HeaderViewHolder{
		void setStickyFactor(float factor);
	}
}
