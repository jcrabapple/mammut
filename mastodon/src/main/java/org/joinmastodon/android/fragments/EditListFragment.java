package org.joinmastodon.android.fragments;

import android.app.Activity;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;

import org.joinmastodon.android.E;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.lists.UpdateList;
import org.joinmastodon.android.api.session.AccountSessionManager;
import org.joinmastodon.android.events.ListUpdatedEvent;
import org.joinmastodon.android.model.FollowList;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.utils.SimpleTextWatcher;

import androidx.recyclerview.widget.RecyclerView;
import me.grishka.appkit.Nav;
import me.grishka.appkit.api.APIRequest;
import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;

public class EditListFragment extends BaseEditListFragment{
	private boolean wasDirty;
	private APIRequest<?> saveRequest;
	private final Runnable confirmDiscardCallback=this::confirmDiscardAndFinish;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.edit_list);
		loadMembers();
		setHasOptionsMenu(true);
	}

	@Override
	protected void onShown(){
		super.onShown();
		updateBackCallback();
	}

	@Override
	protected void onHidden(){
		clearBackCallback();
		super.onHidden();
	}

	@Override
	public void onDestroyView(){
		clearBackCallback();
		super.onDestroyView();
	}

	@Override
	public void onDestroy(){
		if(saveRequest!=null){
			saveRequest.cancel();
			saveRequest=null;
		}
		clearBackCallback();
		removeBackCallback(confirmDiscardCallback);
		super.onDestroy();
	}

	@Override
	protected RecyclerView.Adapter<?> getAdapter(){
		RecyclerView.Adapter<?> adapter=super.getAdapter();
		titleEdit.addTextChangedListener(new SimpleTextWatcher(e->updateBackCallback()));
		showRepliesSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
			@Override
			public void onItemSelected(AdapterView<?> parent, View view, int position, long id){
				updateBackCallback();
			}

			@Override
			public void onNothingSelected(AdapterView<?> parent){}
		});
		updateBackCallback();
		return adapter;
	}

	@Override
	protected void toggleCheckableItem(ListItem<?> item){
		super.toggleCheckableItem(item);
		updateBackCallback();
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater){
		inflater.inflate(R.menu.edit_list, menu);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item){
		int id=item.getItemId();
		if(id==R.id.save){
			saveList();
			return true;
		}else if(id==R.id.delete){
			if(getActivity()==null || followList==null)
				return true;
			new M3AlertDialogBuilder(getActivity())
					.setTitle(R.string.delete_list)
					.setMessage(getString(R.string.delete_list_confirm, followList.title))
					.setPositiveButton(R.string.delete, (dlg, which)->doDeleteList())
					.setNegativeButton(R.string.cancel, null)
					.show();
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	public void onToolbarNavigationClick(){
		if(isDirty()){
			confirmDiscardAndFinish();
		}else{
			super.onToolbarNavigationClick();
		}
	}

	@Override
	protected void onListDeleted(){
		clearBackCallback();
	}

	private void saveList(){
		if(saveRequest!=null || listDeleted || followList==null || titleEdit==null)
			return;
		String rawTitle=titleEdit.getText().toString();
		if(!EditListState.shouldAllowSave(listDeleted, rawTitle)){
			titleEditLayout.setErrorState(getString(R.string.required_form_field_blank));
			return;
		}
		String newTitle=EditListState.normalizeTitle(rawTitle);
		FollowList.RepliesPolicy newRepliesPolicy=getSelectedRepliesPolicy();
		boolean newExclusive=exclusiveItem.checked;
		if(!EditListState.hasChanges(followList.title, followList.repliesPolicy, followList.exclusive, newTitle, newRepliesPolicy, newExclusive)){
			clearBackCallback();
			hideKeyboard();
			Nav.finish(this);
			return;
		}
		saveRequest=new UpdateList(followList.id, newTitle, newRepliesPolicy, newExclusive)
				.setCallback(new Callback<>(){
					@Override
					public void onSuccess(FollowList result){
						saveRequest=null;
						followList=result;
						AccountSessionManager.get(accountID).getCacheController().updateList(result);
						E.post(new ListUpdatedEvent(accountID, result));
						clearBackCallback();
						if(getActivity()!=null){
							hideKeyboard();
							Nav.finish(EditListFragment.this);
						}
					}

					@Override
					public void onError(ErrorResponse error){
						saveRequest=null;
						Activity activity=getActivity();
						if(activity==null)
							return;
						error.showToast(activity);
					}
				})
				.wrapProgress(getActivity(), R.string.saving, true)
				.exec(accountID);
	}

	private boolean isDirty(){
		if(listDeleted || followList==null || titleEdit==null || showRepliesSpinner==null || exclusiveItem==null)
			return false;
		return EditListState.hasChanges(
				followList.title,
				followList.repliesPolicy,
				followList.exclusive,
				EditListState.normalizeTitle(titleEdit.getText().toString()),
				getSelectedRepliesPolicy(),
				exclusiveItem.checked
		);
	}

	private void updateBackCallback(){
		boolean dirty=isDirty();
		if(dirty!=wasDirty){
			wasDirty=dirty;
			if(dirty)
				addBackCallback(confirmDiscardCallback);
			else
				removeBackCallback(confirmDiscardCallback);
		}
	}

	private void clearBackCallback(){
		if(wasDirty){
			wasDirty=false;
			removeBackCallback(confirmDiscardCallback);
		}
	}

	private void confirmDiscardAndFinish(){
		Activity activity=getActivity();
		if(activity==null)
			return;
		if(!isDirty()){
			clearBackCallback();
			Nav.finish(this);
			return;
		}
		new M3AlertDialogBuilder(activity)
				.setTitle(R.string.discard_changes)
				.setPositiveButton(R.string.discard, (dlg, which)->{
					clearBackCallback();
					hideKeyboard();
					Nav.finish(this);
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void hideKeyboard(){
		Activity activity=getActivity();
		if(activity==null || contentView==null)
			return;
		InputMethodManager imm=activity.getSystemService(InputMethodManager.class);
		if(imm!=null)
			imm.hideSoftInputFromWindow(contentView.getWindowToken(), 0);
	}

	/** Pure-Java validation and dirty-state rules for {@link EditListFragment}. */
	static final class EditListState{
		private EditListState(){}

		static String normalizeTitle(String rawTitle){
			return rawTitle==null ? "" : rawTitle.trim();
		}

		static boolean isTitleValid(String normalizedTitle){
			return normalizedTitle!=null && !normalizedTitle.isEmpty();
		}

		static boolean hasChanges(String originalTitle, FollowList.RepliesPolicy originalPolicy, boolean originalExclusive,
								  String newTitle, FollowList.RepliesPolicy newPolicy, boolean newExclusive){
			String orig=originalTitle==null ? "" : originalTitle;
			String next=newTitle==null ? "" : newTitle;
			return !next.equals(orig) || newPolicy!=originalPolicy || newExclusive!=originalExclusive;
		}

		static boolean shouldAllowSave(boolean listDeleted, String rawTitle){
			return !listDeleted && isTitleValid(normalizeTitle(rawTitle));
		}
	}
}
