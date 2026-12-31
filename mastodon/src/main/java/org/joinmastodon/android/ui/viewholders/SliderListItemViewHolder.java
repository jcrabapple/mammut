package org.joinmastodon.android.ui.viewholders;

import android.content.Context;
import android.os.Build;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.SeekBar;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.viewmodel.SliderListItem;

public class SliderListItemViewHolder extends ListItemViewHolder<SliderListItem<?>>{
	private final TextView valueLabel;
	private final SeekBar seekBar;
	private boolean ignoreListener;
	private boolean trackingTouch;

	public SliderListItemViewHolder(Context context, ViewGroup parent){
		super(context, R.layout.item_generic_list_slider, parent);
		valueLabel=findViewById(R.id.slider_value);
		seekBar=findViewById(R.id.slider);
		seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
			@Override
			public void onProgressChanged(SeekBar sb, int progress, boolean fromUser){
				if(ignoreListener || !fromUser || item==null)
					return;
				int newValue=item.minValue+progress;
				item.value=newValue;
				String formatted=formatValue(item, newValue);
				valueLabel.setText(formatted);
				updateAccessibility(formatted);
				if(item.onValueChanged!=null)
					item.onValueChanged.accept(newValue);
				// TalkBack, D-pad, and keyboard adjustments fire onProgressChanged without tracking touch.
				if(!trackingTouch && item.onValueCommitted!=null)
					item.onValueCommitted.accept(newValue);
			}

			@Override
			public void onStartTrackingTouch(SeekBar sb){
				trackingTouch=true;
				ViewParent parentView=seekBar.getParent();
				if(parentView!=null)
					parentView.requestDisallowInterceptTouchEvent(true);
			}

			@Override
			public void onStopTrackingTouch(SeekBar sb){
				trackingTouch=false;
				ViewParent parentView=seekBar.getParent();
				if(parentView!=null)
					parentView.requestDisallowInterceptTouchEvent(false);
				if(item!=null && item.onValueCommitted!=null)
					item.onValueCommitted.accept(item.value);
			}
		});
	}

	@Override
	public void onBind(SliderListItem<?> item){
		super.onBind(item);
		seekBar.setEnabled(item.isEnabled);

		int range=Math.max(0, item.maxValue-item.minValue);
		int clampedValue=Math.max(item.minValue, Math.min(item.maxValue, item.value));
		item.value=clampedValue;
		int progress=Math.max(0, Math.min(range, clampedValue-item.minValue));

		ignoreListener=true;
		seekBar.setMax(range);
		seekBar.setProgress(progress);
		ignoreListener=false;

		String formatted=formatValue(item, clampedValue);
		valueLabel.setText(formatted);
		updateAccessibility(formatted);
	}

	@Override
	public boolean isEnabled(){
		return false;
	}

	private static String formatValue(SliderListItem<?> item, int value){
		return item.valueFormatter!=null ? item.valueFormatter.apply(value) : String.valueOf(value);
	}

	private void updateAccessibility(String formatted){
		CharSequence titleText=title.getText();
		if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
			seekBar.setContentDescription(titleText);
			seekBar.setStateDescription(formatted);
		}else{
			seekBar.setContentDescription(titleText+", "+formatted);
		}
	}
}
