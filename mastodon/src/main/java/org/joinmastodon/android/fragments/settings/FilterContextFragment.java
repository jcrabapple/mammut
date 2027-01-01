package org.joinmastodon.android.fragments.settings;

import android.os.Bundle;
import android.widget.Toast;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.utils.BundleIntentCompat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.stream.Collectors;

public class FilterContextFragment extends BaseSettingsFragment<FilterContext>{
	private EnumSet<FilterContext> context;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_filter_context);
		context=BundleIntentCompat.getEnumSet(getArguments(), "context", FilterContext.class);
		if(context==null)
			context=EnumSet.noneOf(FilterContext.class);
		onDataLoaded(Arrays.stream(FilterContext.values()).map(c->{
			CheckableListItem<FilterContext> item=new CheckableListItem<>(c.getDisplayNameRes(), 0, CheckableListItem.Style.CHECKBOX, context.contains(c), this::onContextItemClick);
			item.parentObject=c;
			item.isEnabled=true;
			return item;
		}).collect(Collectors.toList()));
	}

	private void onContextItemClick(CheckableListItem<FilterContext> item){
		if(!canToggleContext(item.checked, countCheckedItems())){
			Toast.makeText(getActivity(), R.string.settings_filter_context_required, Toast.LENGTH_SHORT).show();
			return;
		}
		toggleCheckableItem(item);
	}

	private int countCheckedItems(){
		int count=0;
		for(ListItem<FilterContext> item:data){
			if(((CheckableListItem<FilterContext>) item).checked)
				count++;
		}
		return count;
	}

	static boolean canToggleContext(boolean currentlyChecked, int checkedCount){
		return !currentlyChecked || checkedCount>1;
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	public void onStop(){
		super.onStop();
		context=EnumSet.noneOf(FilterContext.class);
		for(ListItem<FilterContext> item:data){
			if(((CheckableListItem<FilterContext>) item).checked)
				context.add(item.parentObject);
		}
		Bundle args=new Bundle();
		args.putSerializable("context", context);
		setResult(true, args);
	}
}
