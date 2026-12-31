package org.joinmastodon.android.model.viewmodel;

import org.joinmastodon.android.R;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

public class SliderListItem<T> extends ListItem<T>{
	public final int minValue;
	public final int maxValue;
	public int value;
	public final IntFunction<String> valueFormatter;
	public final IntConsumer onValueChanged;
	public final IntConsumer onValueCommitted;

	public SliderListItem(
			@StringRes int titleRes,
			@DrawableRes int iconRes,
			int minValue,
			int maxValue,
			int value,
			IntFunction<String> valueFormatter,
			IntConsumer onValueChanged,
			IntConsumer onValueCommitted
	){
		super(titleRes, 0, iconRes, null);
		// ListItem disables rows without an onClick callback; slider rows stay enabled by default.
		this.isEnabled=true;
		this.minValue=minValue;
		this.maxValue=Math.max(minValue, maxValue);
		this.value=Math.max(this.minValue, Math.min(this.maxValue, value));
		this.valueFormatter=valueFormatter;
		this.onValueChanged=onValueChanged;
		this.onValueCommitted=onValueCommitted;
	}

	@Override
	public int getItemViewType(){
		return R.id.list_item_slider;
	}
}
