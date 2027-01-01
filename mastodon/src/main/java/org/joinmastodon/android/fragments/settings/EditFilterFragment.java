package org.joinmastodon.android.fragments.settings;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Parcelable;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.Toast;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.MastodonAPIRequest;
import org.joinmastodon.android.api.requests.filters.CreateFilter;
import org.joinmastodon.android.api.requests.filters.DeleteFilter;
import org.joinmastodon.android.api.requests.filters.UpdateFilter;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.SettingsFilterCreatedOrUpdatedEvent;
import org.joinmastodon.android.events.SettingsFilterDeletedEvent;
import org.joinmastodon.android.model.Filter;
import org.joinmastodon.android.model.FilterAction;
import org.joinmastodon.android.model.FilterContext;
import org.joinmastodon.android.model.FilterKeyword;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.utils.SimpleTextWatcher;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.FloatingHintEditTextLayout;
import org.joinmastodon.android.utils.BundleIntentCompat;
import org.parceler.Parcels;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.MergeRecyclerAdapter;
import me.grishka.appkit.utils.SingleViewRecyclerAdapter;

public class EditFilterFragment extends BaseSettingsFragment<Void>{
	private static final int WORDS_RESULT=370;
	private static final int CONTEXT_RESULT=651;

	private Filter filter;
	private ListItem<Void> durationItem, wordsItem, contextItem;
	private CheckableListItem<Void> warnItem, blurItem, hideItem;
	private FloatingHintEditTextLayout titleEditLayout;
	private EditText titleEdit;

	private Instant endsAt;
	private ArrayList<FilterKeyword> keywords=new ArrayList<>();
	private ArrayList<String> deletedWordIDs=new ArrayList<>();
	private EnumSet<FilterContext> context=EnumSet.allOf(FilterContext.class);
	private boolean dirty;
	private boolean wasDirty;

	private Runnable confirmCallback=()->{
		if(isDirty()){
			UiUtils.showConfirmationAlert(getActivity(), R.string.discard_changes, 0, R.string.discard, ()->Nav.finish(this));
		}
	};

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		filter=Parcels.unwrap(BundleIntentCompat.getParcelable(getArguments(), "filter", Parcelable.class));
		setTitle(filter==null ? R.string.settings_add_filter : R.string.settings_edit_filter);
		// MAMMUT: F2 — unknown/absent actions degrade to Warn, matching the timeline rendering
		FilterAction initialAction=filter==null || filter.filterAction==null ? FilterAction.WARN : filter.filterAction;
		ArrayList<ListItem<Void>> items=new ArrayList<>();
		items.add(durationItem=new ListItem<>(R.string.settings_filter_duration, 0, this::onDurationClick));
		items.add(wordsItem=new ListItem<>(R.string.settings_filter_muted_words, 0, this::onWordsClick));
		items.add(contextItem=new ListItem<>(R.string.settings_filter_context, 0, this::onContextClick));
		items.add(warnItem=new CheckableListItem<>(R.string.settings_filter_show_cw, R.string.settings_filter_show_cw_explanation, CheckableListItem.Style.RADIO, initialAction==FilterAction.WARN, this::onFilterActionClick));
		// MAMMUT: F2 — Blur needs Mastodon 4.4 (API v5). It is offered only when the cached
		// instance info reports that capability, unless the filter being edited already uses it
		// (which can only have come from a server that supports it). Blur results are rendered
		// regardless of what the instance reports.
		if(supportsBlurCreation() || initialAction==FilterAction.BLUR)
			items.add(blurItem=new CheckableListItem<>(R.string.filter_action_blur, R.string.settings_filter_blur_explanation, CheckableListItem.Style.RADIO, initialAction==FilterAction.BLUR, this::onFilterActionClick));
		items.add(hideItem=new CheckableListItem<>(R.string.filter_action_hide, R.string.settings_filter_hide_explanation, CheckableListItem.Style.RADIO, initialAction==FilterAction.HIDE, this::onFilterActionClick));
		onDataLoaded(items);

		if(filter!=null){
			endsAt=filter.expiresAt;
			keywords.addAll(filter.keywords);
			context=filter.context==null || filter.context.isEmpty()
					? EnumSet.noneOf(FilterContext.class)
					: EnumSet.copyOf(filter.context);
			data.add(new ListItem<>(R.string.settings_delete_filter, 0, this::onDeleteClick, R.attr.colorM3Error, false));
		}

		updateDurationItem();
		updateWordsItem();
		updateContextItem();
		setHasOptionsMenu(true);
		setRetainInstance(true);
	}

	@Override
	public void onDestroy(){
		removeBackCallback(confirmCallback);
		super.onDestroy();
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		titleEditLayout=(FloatingHintEditTextLayout) getActivity().getLayoutInflater().inflate(R.layout.floating_hint_edit_text, list, false);
		titleEdit=titleEditLayout.findViewById(R.id.edit);
		titleEdit.setHint(R.string.settings_filter_title);
		titleEditLayout.updateHint();
		if(filter!=null)
			titleEdit.setText(filter.title);
		titleEdit.addTextChangedListener(new SimpleTextWatcher(e->updateBackCallback()));

		MergeRecyclerAdapter adapter=new MergeRecyclerAdapter();
		adapter.addAdapter(new SingleViewRecyclerAdapter(titleEditLayout));
		adapter.addAdapter(super.getAdapter());
		return adapter;
	}

	@Override
	protected int indexOfItemsAdapter(){
		return 1;
	}

	private void onDurationClick(ListItem<Void> item_){
		int[] durationOptions={
				1800,
				3600,
				12*3600,
				24*3600,
				3*24*3600,
				7*24*3600
		};
		ArrayList<String> options=Arrays.stream(durationOptions).mapToObj(d->UiUtils.formatDuration(getActivity(), d)).collect(Collectors.toCollection(ArrayList<String>::new));
		options.add(0, getString(R.string.filter_duration_forever));
		options.add(getString(R.string.filter_duration_custom));
		AlertDialog alert=new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.settings_filter_duration_title)
				.setSupportingText(endsAt==null ? null : formatEndsAt(endsAt))
				.setSingleChoiceItems(options.toArray(new String[0]), -1, (dlg, item)->{
					AlertDialog a=(AlertDialog) dlg;
					if(item==options.size()-1){ // custom
						showCustomDurationAlert(null, date->{
							if(date==null){
								a.getListView().setItemChecked(item, false);
							}else{
								Instant newEnd=date;
								if(!Objects.equals(endsAt, newEnd)){
									endsAt=newEnd;
									updateDurationItem();
									dirty=true;
								}
								a.dismiss();
							}
						});
					}else{
						Instant newEnd;
						if(item==0){
							newEnd=null;
						}else{
							newEnd=Instant.now().plusSeconds(durationOptions[item-1]);
						}
						if(!Objects.equals(endsAt, newEnd)){
							endsAt=newEnd;
							updateDurationItem();
							dirty=true;
						}
						a.dismiss();
					}
					updateBackCallback();
				})
				.show();
		alert.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
	}

	private void showCustomDurationAlert(Instant currentValue, Consumer<Instant> callback){
		DatePicker picker=new DatePicker(getActivity());
		picker.setMinDate(LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()*1000L);
		if(currentValue!=null){
			ZonedDateTime dt=currentValue.atZone(ZoneId.systemDefault());
			picker.updateDate(dt.getYear(), dt.getMonthValue()-1, dt.getDayOfMonth());
		}
		AlertDialog alert=new M3AlertDialogBuilder(getActivity())
				.setView(picker)
				.setPositiveButton(R.string.ok, (dlg, item)->{
					((AlertDialog)dlg).setOnDismissListener(null);
					callback.accept(LocalDate.of(picker.getYear(), picker.getMonth()+1, picker.getDayOfMonth()).atStartOfDay(ZoneId.systemDefault()).toInstant());
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
		alert.setOnDismissListener(dialog->callback.accept(null));
	}

	private void onWordsClick(ListItem<Void> item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putParcelableArrayList("words", (ArrayList<? extends Parcelable>) keywords.stream().map(Parcels::wrap).collect(Collectors.toCollection(ArrayList::new)));
		Nav.goForResult(getActivity(), FilterWordsFragment.class, args, WORDS_RESULT, this);
	}

	private void onContextClick(ListItem<Void> item){
		Bundle args=new Bundle();
		args.putString("account", accountID);
		args.putSerializable("context", context);
		Nav.goForResult(getActivity(), FilterContextFragment.class, args, CONTEXT_RESULT, this);
	}

	private void onDeleteClick(ListItem<Void> item_){
		AlertDialog alert=new M3AlertDialogBuilder(getActivity())
				.setTitle(getString(R.string.settings_delete_filter_title, filter.title))
				.setMessage(R.string.settings_delete_filter_confirmation)
				.setPositiveButton(R.string.delete, (dlg, item)->deleteFilter())
				.setNegativeButton(R.string.cancel, null)
				.show();
		alert.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(UiUtils.getThemeColor(getActivity(), R.attr.colorM3Error));
	}

	private void updateDurationItem(){
		if(endsAt==null){
			durationItem.subtitle=getString(R.string.filter_duration_forever);
		}else{
			durationItem.subtitle=formatEndsAt(endsAt);
		}
		rebindItem(durationItem);
	}

	private String formatEndsAt(Instant endsAt){
		int resId=isExpiredAt(endsAt, Instant.now()) ? R.string.settings_filter_ended : R.string.settings_filter_ends;
		return getString(resId, UiUtils.formatRelativeTimestampAsMinutesAgo(getActivity(), endsAt, false));
	}

	private void updateWordsItem(){
		wordsItem.subtitle=getResources().getQuantityString(R.plurals.settings_x_muted_words, keywords.size(), keywords.size());
		rebindItem(wordsItem);
	}

	private void updateContextItem(){
		List<String> values=context.stream().map(c->getString(c.getDisplayNameRes())).collect(Collectors.toList());
		contextItem.subtitle=switch(values.size()){
			case 0 -> null;
			case 1 -> values.get(0);
			case 2 -> getString(R.string.selection_2_options, values.get(0), values.get(1));
			case 3 -> getString(R.string.selection_3_options, values.get(0), values.get(1), values.get(2));
			default -> getString(R.string.selection_4_or_more, values.get(0), values.get(1), values.size()-2);
		};
		rebindItem(contextItem);
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.settings_edit_filter, menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		if(item.getItemId()==R.id.save){
			saveFilter();
		}
		return true;
	}

	private void saveFilter(){
		String title=normalizeTitle(titleEdit.getText());
		if(title.isEmpty()){
			titleEditLayout.setErrorState(getString(R.string.required_form_field_blank));
			return;
		}
		if(!hasValidContext(context)){
			Toast.makeText(getActivity(), R.string.settings_filter_context_required, Toast.LENGTH_SHORT).show();
			return;
		}
		FilterAction action=getSelectedAction();
		int expiresIn=computeExpiresInSeconds(endsAt, Instant.now());
		MastodonAPIRequest<Filter> req;
		if(filter==null){
			req=new CreateFilter(title, context, action, expiresIn, keywords);
		}else{
			req=new UpdateFilter(filter.id, title, context, action, expiresIn, keywords, deletedWordIDs);
		}
		req.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Filter result){
						E.post(new SettingsFilterCreatedOrUpdatedEvent(accountID, result));
						Nav.finish(EditFilterFragment.this);
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(getActivity());
					}
				})
				.wrapProgress(getActivity(), R.string.saving, true)
				.exec(accountID);
	}

	private void deleteFilter(){
		new DeleteFilter(filter.id)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(Void result){
						E.post(new SettingsFilterDeletedEvent(accountID, filter.id));
						Nav.finish(EditFilterFragment.this);
					}

					@Override
					public void onError(ErrorResponse error){
						error.showToast(getActivity());
					}
				})
				.wrapProgress(getActivity(), R.string.deleting, false)
				.exec(accountID);
	}

	@Override
	public void onFragmentResult(int reqCode, boolean success, Bundle result){
		if(success){
			if(reqCode==CONTEXT_RESULT){
				EnumSet<FilterContext> context=BundleIntentCompat.getEnumSet(result, "context", FilterContext.class);
				if(hasValidContext(context) && !context.equals(this.context)){
					this.context=context;
					dirty=true;
					updateContextItem();
				}
			}else if(reqCode==WORDS_RESULT){
				ArrayList<FilterKeyword> old=new ArrayList<>(keywords);
				keywords.clear();
				BundleIntentCompat.getParcelableArrayList(result, "words", Parcelable.class).stream().map(p->(FilterKeyword)Parcels.unwrap(p)).forEach(keywords::add);
				if(!old.equals(keywords)){
					dirty=true;
					updateWordsItem();
				}
				deletedWordIDs.addAll(result.getStringArrayList("deleted"));
			}
			updateBackCallback();
		}
	}

	private boolean isDirty(){
		String currentTitle=titleEdit==null ? "" : titleEdit.getText().toString();
		return isDirty(dirty, filter, currentTitle, getSelectedAction());
	}

	static String normalizeTitle(CharSequence raw){
		return raw==null ? "" : raw.toString().trim();
	}

	static boolean hasValidContext(EnumSet<FilterContext> context){
		return context!=null && !context.isEmpty();
	}

	static boolean isExpiredAt(Instant endsAt, Instant now){
		return endsAt!=null && !endsAt.isAfter(now);
	}

	static int computeExpiresInSeconds(Instant endsAt, Instant now){
		if(endsAt==null || !endsAt.isAfter(now))
			return 0;
		long seconds=endsAt.getEpochSecond()-now.getEpochSecond();
		if(seconds<=0)
			return 1;
		return (int) Math.min(Integer.MAX_VALUE, seconds);
	}

	static boolean isDirty(boolean dirtyFlag, Filter filter, String currentTitle, FilterAction selectedAction){
		FilterAction initialAction=filter==null || filter.filterAction==null ? FilterAction.WARN : filter.filterAction;
		String title=currentTitle==null ? "" : currentTitle;
		boolean titleChanged=filter==null
				? !normalizeTitle(title).isEmpty()
				: !title.equals(filter.title);
		return dirtyFlag || titleChanged || selectedAction!=initialAction;
	}

	private FilterAction getSelectedAction(){
		if(warnItem.checked)
			return FilterAction.WARN;
		if(blurItem!=null && blurItem.checked)
			return FilterAction.BLUR;
		return FilterAction.HIDE;
	}

	private boolean supportsBlurCreation(){
		return AccountSessionManager.get(accountID).getInstance().map(instance->instance.getApiVersion()>=5).orElse(false);
	}

	private void onFilterActionClick(CheckableListItem<Void> item){
		if(item.checked)
			return;
		warnItem.setChecked(item==warnItem);
		if(blurItem!=null)
			blurItem.setChecked(item==blurItem);
		hideItem.setChecked(item==hideItem);
		rebindItem(warnItem);
		if(blurItem!=null)
			rebindItem(blurItem);
		rebindItem(hideItem);
		updateBackCallback();
	}

	private void updateBackCallback(){
		boolean dirty=isDirty();
		if(dirty!=wasDirty){
			wasDirty=dirty;
			if(dirty)
				addBackCallback(confirmCallback);
			else
				removeBackCallback(confirmCallback);
		}
	}
}
