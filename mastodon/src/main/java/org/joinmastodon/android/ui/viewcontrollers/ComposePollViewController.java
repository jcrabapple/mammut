package org.joinmastodon.android.ui.viewcontrollers;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.AlertDialog;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import org.joinmastodon.android.R;
import org.joinmastodon.android.api.requests.statuses.CreateStatus;
import org.joinmastodon.android.drafts.PollDraft;
import org.joinmastodon.android.fragments.ComposeFragment;
import org.joinmastodon.android.fragments.ScheduledEditPolicy;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.Poll;
import org.joinmastodon.android.model.ScheduledStatus;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;
import org.joinmastodon.android.ui.OutlineProviders;
import org.joinmastodon.android.ui.drawables.EmptyDrawable;
import org.joinmastodon.android.ui.text.LengthLimitHighlighter;
import org.joinmastodon.android.ui.utils.SimpleTextWatcher;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.joinmastodon.android.ui.views.CheckableLinearLayout;
import org.joinmastodon.android.ui.views.ReorderableLinearLayout;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import me.grishka.appkit.utils.CubicBezierInterpolator;
import me.grishka.appkit.utils.V;

public class ComposePollViewController{
	private static final int[] POLL_LENGTH_OPTIONS={
			5*60,
			30*60,
			3600,
			6*3600,
			24*3600,
			3*24*3600,
			7*24*3600,
	};
	
	private final ComposeFragment fragment;
	private ViewGroup pollWrap;

	private ReorderableLinearLayout pollOptionsView;
	private TextView pollErrorText;
	private View addPollOptionBtn;
	private ImageView deletePollOptionBtn;
	private ViewGroup pollSettingsView;
	private View pollPoof;
	private View pollDurationButton, pollStyleButton;
	private TextView pollDurationValue, pollStyleValue;

	private int pollDuration=24*3600;
	private boolean pollIsMultipleChoice;
	private ArrayList<DraftPollOption> pollOptions=new ArrayList<>();
	private boolean pollChanged;

	private int maxPollOptions=4;
	private int maxPollOptionLength=50;

	public ComposePollViewController(ComposeFragment fragment){
		this.fragment=fragment;
	}

	public void setView(View view, Bundle savedInstanceState){
		pollWrap=view.findViewById(R.id.poll_wrap);

		Instance instance=fragment.instance;
		if(instance!=null && instance.configuration!=null && instance.configuration.polls!=null && instance.configuration.polls.maxOptions>0)
			maxPollOptions=instance.configuration.polls.maxOptions;
		if(instance!=null && instance.configuration!=null && instance.configuration.polls!=null && instance.configuration.polls.maxCharactersPerOption>0)
			maxPollOptionLength=instance.configuration.polls.maxCharactersPerOption;

		pollOptionsView=pollWrap.findViewById(R.id.poll_options);
		pollErrorText=pollWrap.findViewById(R.id.poll_error);
		addPollOptionBtn=pollWrap.findViewById(R.id.add_poll_option);
		deletePollOptionBtn=pollWrap.findViewById(R.id.delete_poll_option);
		pollSettingsView=pollWrap.findViewById(R.id.poll_settings);
		pollPoof=pollWrap.findViewById(R.id.poll_poof);

		addPollOptionBtn.setOnClickListener(v->{
			createDraftPollOption(true).edit.requestFocus();
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
		});
		pollOptionsView.setMoveInBothDimensions(true);
		pollOptionsView.setDragListener(new OptionDragListener());
		pollOptionsView.setDividerDrawable(new EmptyDrawable(1, V.dp(8)));
		pollDurationButton=pollWrap.findViewById(R.id.poll_duration);
		pollDurationValue=pollWrap.findViewById(R.id.poll_duration_value);
		pollDurationButton.setOnClickListener(v->showPollDurationAlert());
		pollStyleButton=pollWrap.findViewById(R.id.poll_style);
		pollStyleValue=pollWrap.findViewById(R.id.poll_style_value);
		pollStyleButton.setOnClickListener(v->showPollStyleAlert());

		if(!fragment.getWasDetached() && savedInstanceState!=null && savedInstanceState.containsKey("pollOptions")){ // Fragment was recreated without retaining instance
			pollWrap.setVisibility(View.VISIBLE);
			for(String oldText:savedInstanceState.getStringArrayList("pollOptions")){
				DraftPollOption opt=createDraftPollOption(false);
				opt.edit.setText(oldText);
			}
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
			pollDuration=savedInstanceState.getInt("pollDuration");
			pollIsMultipleChoice=savedInstanceState.getBoolean("pollMultiple");
			pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
			pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
		}else if(savedInstanceState!=null && !pollOptions.isEmpty()){ // Fragment was recreated but instance was retained
			pollWrap.setVisibility(View.VISIBLE);
			ArrayList<DraftPollOption> oldOptions=new ArrayList<>(pollOptions);
			pollOptions.clear();
			for(DraftPollOption oldOpt:oldOptions){
				DraftPollOption opt=createDraftPollOption(false);
				opt.edit.setText(oldOpt.edit.getText());
			}
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
			pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
			pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
		}else if(savedInstanceState==null && fragment.editingStatus!=null && fragment.editingStatus.poll!=null){
			pollWrap.setVisibility(View.VISIBLE);
			for(Poll.Option eopt:fragment.editingStatus.poll.options){
				DraftPollOption opt=createDraftPollOption(false);
				opt.edit.setText(eopt.title);
			}
			pollDuration=(int)fragment.editingStatus.poll.expiresAt.minus(fragment.editingStatus.createdAt.toEpochMilli(), ChronoUnit.MILLIS).getEpochSecond();
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
			pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
			pollIsMultipleChoice=fragment.editingStatus.poll.multiple;
			pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
		}else if(savedInstanceState==null && fragment.editingScheduledStatus!=null && fragment.editingScheduledStatus.params!=null && fragment.editingScheduledStatus.params.poll!=null && fragment.editingScheduledStatus.params.poll.options!=null && !fragment.editingScheduledStatus.params.poll.options.isEmpty()){
			ScheduledStatus.ScheduledPoll sp=fragment.editingScheduledStatus.params.poll;
			pollWrap.setVisibility(View.VISIBLE);
			for(String optText:sp.options){
				DraftPollOption opt=createDraftPollOption(false);
				opt.edit.setText(optText);
			}
			pollDuration=ScheduledEditPolicy.parsePollExpiresIn(sp.expiresIn);
			pollIsMultipleChoice=sp.multiple;
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
			pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
			pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
		}else{
			pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), 24*3600));
			pollStyleValue.setText(R.string.compose_poll_single_choice);
		}
	}

	private DraftPollOption createDraftPollOption(boolean animated){
		DraftPollOption option=new DraftPollOption();
		option.view=LayoutInflater.from(fragment.getActivity()).inflate(R.layout.compose_poll_option, pollOptionsView, false);
		option.edit=option.view.findViewById(R.id.edit);
		option.removeBtn=option.view.findViewById(R.id.remove_poll_option);
		option.dragger=option.view.findViewById(R.id.dragger_thingy);

		option.removeBtn.setOnClickListener(v->removePollOption(option, true));
		option.dragger.setOnLongClickListener(v->{
			pollOptionsView.startDragging(option.view);
			return true;
		});
		option.edit.addTextChangedListener(new SimpleTextWatcher(e->{
			if(!fragment.isCreatingView())
				pollChanged=true;
			updatePollValidationUi();
			fragment.updatePublishButtonState();
		}));
		option.view.setOutlineProvider(OutlineProviders.roundedRect(4));
		option.view.setClipToOutline(true);
		option.view.setTag(option);

		if(animated)
			UiUtils.beginLayoutTransition(pollWrap);
		pollOptionsView.addView(option.view);
		pollOptions.add(option);
		addPollOptionBtn.setEnabled(pollOptions.size()<maxPollOptions);
		option.edit.addTextChangedListener(new LengthLimitHighlighter(fragment.getActivity(), maxPollOptionLength).setListener(isOverLimit->{
			option.isOverLimit=isOverLimit;
			updateOptionBorder(option);
		}));
		return option;
	}

	private void removePollOption(DraftPollOption option, boolean animated){
		if(pollOptions.size()<=2)
			return;
		if(animated)
			UiUtils.beginLayoutTransition(pollWrap);
		pollOptions.remove(option);
		pollOptionsView.removeView(option.view);
		pollChanged=true;
		addPollOptionBtn.setEnabled(pollOptions.size()<maxPollOptions);
		updatePollOptionHints();
		updateRemoveButtonsVisibility();
		updatePollValidationUi();
		fragment.updatePublishButtonState();
	}

	private void updateRemoveButtonsVisibility(){
		int vis=pollOptions.size()>2 ? View.VISIBLE : View.GONE;
		for(DraftPollOption option:pollOptions){
			if(option.removeBtn!=null)
				option.removeBtn.setVisibility(vis);
		}
	}

	private void updateOptionBorder(DraftPollOption option){
		if(fragment.getActivity()==null)
			return;
		boolean showError=option.isOverLimit || option.isDuplicate || option.isOverDelete;
		option.view.setForeground(fragment.getResources().getDrawable(
				showError ? R.drawable.bg_m3_outlined_text_field_error_nopad : R.drawable.bg_m3_outlined_text_field_nopad,
				fragment.getActivity().getTheme()));
	}

	private void updatePollValidationUi(){
		if(pollErrorText==null)
			return;
		if(fragment.getActivity()==null || !fragment.isAdded())
			return;
		if(pollOptions.isEmpty()){
			if(pollErrorText.getVisibility()!=View.GONE)
				pollErrorText.setVisibility(View.GONE);
			return;
		}
		ArrayList<String> raw=new ArrayList<>(pollOptions.size());
		boolean allBlank=true;
		for(DraftPollOption opt:pollOptions){
			String text=opt.edit.getText().toString();
			raw.add(text);
			if(!text.trim().isEmpty())
				allBlank=false;
		}
		PollValidator validation=PollValidator.validate(raw, maxPollOptions, maxPollOptionLength);
		Set<Integer> duplicateIndices=PollValidator.findDuplicateIndices(raw);
		for(int i=0;i<pollOptions.size();i++){
			DraftPollOption opt=pollOptions.get(i);
			boolean dup=duplicateIndices.contains(i);
			if(opt.isDuplicate!=dup){
				opt.isDuplicate=dup;
				updateOptionBorder(opt);
			}
		}
		String msg=null;
		if(!validation.isValid() && !(validation.issue==PollValidator.Issue.TOO_FEW_OPTIONS && !pollChanged && allBlank)){
			msg=switch(validation.issue){
				case DUPLICATE_OPTION -> fragment.getString(R.string.poll_error_duplicate);
				case TOO_FEW_OPTIONS -> fragment.getString(R.string.poll_error_too_few);
				case OPTION_TOO_LONG -> fragment.getString(R.string.poll_error_too_long, maxPollOptionLength);
				case TOO_MANY_OPTIONS -> fragment.getString(R.string.poll_error_too_many, maxPollOptions);
				case NONE -> null;
			};
		}
		if(msg!=null){
			if(!TextUtils.equals(pollErrorText.getText(), msg))
				pollErrorText.setText(msg);
			if(pollErrorText.getVisibility()!=View.VISIBLE)
				pollErrorText.setVisibility(View.VISIBLE);
		}else if(pollErrorText.getVisibility()!=View.GONE){
			pollErrorText.setVisibility(View.GONE);
		}
	}

	private void updatePollOptionHints(){
		int i=0;
		for(DraftPollOption option:pollOptions){
			option.edit.setHint(fragment.getString(R.string.poll_option_hint, ++i));
		}
	}

	private void onSwapPollOptions(int oldIndex, int newIndex){
		pollOptions.add(newIndex, pollOptions.remove(oldIndex));
		updatePollOptionHints();
		pollChanged=true;
	}

	private void showPollDurationAlert(){
		String[] options=new String[POLL_LENGTH_OPTIONS.length];
		int selectedOption=-1;
		for(int i=0;i<POLL_LENGTH_OPTIONS.length;i++){
			int l=POLL_LENGTH_OPTIONS[i];
			options[i]=UiUtils.formatDuration(fragment.getContext(), l);
			if(l==pollDuration)
				selectedOption=i;
		}
		new M3AlertDialogBuilder(fragment.getActivity())
				.setSingleChoiceItems(options, selectedOption, (dialog, which)->{
					pollDuration=POLL_LENGTH_OPTIONS[which];
					pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
					pollChanged=true;
					fragment.updatePublishButtonState();
					dialog.dismiss();
				})
				.setTitle(R.string.poll_length)
				.show();
	}

	private void showPollStyleAlert(){
		AlertDialog alert=new M3AlertDialogBuilder(fragment.getActivity())
				.setView(R.layout.poll_style)
				.setTitle(R.string.poll_style_title)
				.show();
		CheckableLinearLayout multiple=alert.findViewById(R.id.multiple_choice);
		CheckableLinearLayout single=alert.findViewById(R.id.single_choice);
		single.setChecked(!pollIsMultipleChoice);
		multiple.setChecked(pollIsMultipleChoice);
		View.OnClickListener listener=v->{
			int id=v.getId();
			pollIsMultipleChoice=id==R.id.multiple_choice;
			pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
			pollChanged=true;
			fragment.updatePublishButtonState();
			alert.dismiss();
		};
		single.setOnClickListener(listener);
		multiple.setOnClickListener(listener);
	}
	
	public void onSaveInstanceState(Bundle outState){
		if(!pollOptions.isEmpty()){
			ArrayList<String> opts=new ArrayList<>();
			for(DraftPollOption opt:pollOptions){
				opts.add(opt.edit.getText().toString());
			}
			outState.putStringArrayList("pollOptions", opts);
			outState.putInt("pollDuration", pollDuration);
			outState.putBoolean("pollMultiple", pollIsMultipleChoice);
		}
	}

	public boolean isEmpty(){
		return pollOptions.isEmpty();
	}

	public int getNonEmptyOptionsCount(){
		int nonEmptyPollOptionsCount=0;
		for(DraftPollOption opt:pollOptions){
			if(opt.edit.length()>0)
				nonEmptyPollOptionsCount++;
		}
		return nonEmptyPollOptionsCount;
	}

	public void toggle(){
		if(pollOptions.isEmpty()){
			pollWrap.setVisibility(View.VISIBLE);
			for(int i=0;i<2;i++)
				createDraftPollOption(false);
			updatePollOptionHints();
			updateRemoveButtonsVisibility();
			updatePollValidationUi();
		}else{
			pollWrap.setVisibility(View.GONE);
			addPollOptionBtn.setVisibility(View.VISIBLE);
			pollOptionsView.removeAllViews();
			pollOptions.clear();
			pollDuration=24*3600;
			updatePollValidationUi();
		}
	}

	public boolean isShown(){
		return !pollOptions.isEmpty();
	}

	public boolean isPollChanged(){
		return pollChanged;
	}

	public CreateStatus.Request.Poll getPollForRequest(){
		CreateStatus.Request.Poll poll=new CreateStatus.Request.Poll();
		poll.expiresIn=pollDuration;
		poll.multiple=pollIsMultipleChoice;
		// R1 F9: the request carries exactly what the one validity rule
		// accepts — trimmed, non-blank options.
		for(DraftPollOption opt:pollOptions){
			String text=opt.edit.getText().toString().trim();
			if(!text.isEmpty())
				poll.options.add(text);
		}
		return poll;
	}

	/**
	 * Audit R1 F9 — the single poll-validity rule, shared by the publish
	 * gate, the schedule gate, and the request builder: options are
	 * trimmed, blanks do not count, duplicates (exact, after trimming) and
	 * grapheme-over-limit options reject the poll, and at least two options
	 * must remain. {@link PollValidator} is the pure, JVM-testable form.
	 */
	public PollValidator validatePoll(){
		if(pollOptions.isEmpty())
			return PollValidator.validate(Collections.emptyList(), maxPollOptions, maxPollOptionLength);
		ArrayList<String> raw=new ArrayList<>(pollOptions.size());
		for(DraftPollOption opt:pollOptions)
			raw.add(opt.edit.getText().toString());
		return PollValidator.validate(raw, maxPollOptions, maxPollOptionLength);
	}

	public boolean isPollValidForPosting(){
		return validatePoll().isValid();
	}

	public static class PollValidator{
		public enum Issue{
			NONE,
			/** Fewer than two trimmed, non-blank options. */
			TOO_FEW_OPTIONS,
			TOO_MANY_OPTIONS,
			DUPLICATE_OPTION,
			/** An option exceeds the grapheme limit (astral emoji count once). */
			OPTION_TOO_LONG
		}

		public final Issue issue;
		/** The offending option index, or -1 for whole-poll issues. */
		public final int optionIndex;

		private PollValidator(Issue issue, int optionIndex){
			this.issue=issue;
			this.optionIndex=optionIndex;
		}

		public boolean isValid(){
			return issue==Issue.NONE;
		}

		public static PollValidator validate(List<String> rawOptions, int maxOptions, int maxCharsPerOption){
			ArrayList<String> options=new ArrayList<>();
			for(int i=0;i<rawOptions.size();i++){
				String text=rawOptions.get(i).trim();
				if(text.isEmpty())
					continue;
				if(LengthLimitHighlighter.WeightedCount.plainGraphemes(text)>maxCharsPerOption)
					return new PollValidator(Issue.OPTION_TOO_LONG, i);
				if(options.contains(text))
					return new PollValidator(Issue.DUPLICATE_OPTION, i);
				options.add(text);
			}
			// An empty list is "no poll", not a broken one; callers decide
			// whether a poll is required at all.
			if(rawOptions.isEmpty())
				return new PollValidator(Issue.NONE, -1);
			if(options.size()<2)
				return new PollValidator(Issue.TOO_FEW_OPTIONS, -1);
			if(options.size()>maxOptions)
				return new PollValidator(Issue.TOO_MANY_OPTIONS, -1);
			return new PollValidator(Issue.NONE, -1);
		}

		/**
		 * Returns the indices of all non-blank poll options whose trimmed text
		 * appears more than once, so every offending row can be highlighted.
		 */
		public static Set<Integer> findDuplicateIndices(List<String> rawOptions){
			HashMap<String, Integer> firstSeen=new HashMap<>();
			HashSet<Integer> duplicates=new HashSet<>();
			for(int i=0;i<rawOptions.size();i++){
				String text=rawOptions.get(i).trim();
				if(text.isEmpty())
					continue;
				Integer first=firstSeen.putIfAbsent(text, i);
				if(first!=null){
					duplicates.add(first);
					duplicates.add(i);
				}
			}
			return duplicates;
		}
	}

	/**
	 * MAMMUT: Composer 2.0 (§1) — the durable snapshot of the poll for a draft.
	 * Null when the poll UI was never opened or was toggled off.
	 */
	public PollDraft getDraftPoll(){
		if(pollOptions.isEmpty())
			return null;
		PollDraft d=new PollDraft();
		d.expiresIn=pollDuration;
		d.multiple=pollIsMultipleChoice;
		for(DraftPollOption opt:pollOptions)
			d.options.add(opt.edit.getText().toString());
		return d;
	}

	/**
	 * MAMMUT: Composer 2.0 (§3) — restores a poll saved in a draft. No default
	 * poll state leaks in: options, duration and style all come from the draft.
	 */
	public void restorePoll(PollDraft d){
		if(d==null || d.options.isEmpty())
			return;
		pollWrap.setVisibility(View.VISIBLE);
		for(String text:d.options){
			DraftPollOption opt=createDraftPollOption(false);
			opt.edit.setText(text);
		}
		updatePollOptionHints();
		updateRemoveButtonsVisibility();
		updatePollValidationUi();
		pollDuration=d.expiresIn;
		pollIsMultipleChoice=d.multiple;
		pollDurationValue.setText(UiUtils.formatDuration(fragment.getContext(), pollDuration));
		pollStyleValue.setText(pollIsMultipleChoice ? R.string.compose_poll_multiple_choice : R.string.compose_poll_single_choice);
		pollChanged=true;
	}

	private static class DraftPollOption{
		public EditText edit;
		public View view;
		public View removeBtn;
		public View dragger;
		public boolean isOverLimit;
		public boolean isDuplicate;
		public boolean isOverDelete;
	}

	private class OptionDragListener implements ReorderableLinearLayout.OnDragListener{
		private boolean isOverDelete;
		private RectF rect1, rect2;
		private Animator deletionStateAnimator;

		public OptionDragListener(){
			rect1=new RectF();
			rect2=new RectF();
		}

		@Override
		public void onSwapItems(int oldIndex, int newIndex){
			onSwapPollOptions(oldIndex, newIndex);
		}

		@Override
		public void onDragStart(View view){
			isOverDelete=false;
			ReorderableLinearLayout.OnDragListener.super.onDragStart(view);
			DraftPollOption dpo=(DraftPollOption) view.getTag();
			dpo.isOverDelete=false;
			int color=UiUtils.getThemeColor(fragment.getActivity(), R.attr.colorM3OnSurface);
			ObjectAnimator anim=ObjectAnimator.ofArgb(dpo.edit, "backgroundColor", color & 0xffffff, color & 0x29ffffff);
			anim.setDuration(150);
			anim.setInterpolator(CubicBezierInterpolator.DEFAULT);
			anim.start();
			fragment.mainLayout.setClipChildren(false);
			if(pollOptions.size()>2){
//					UiUtils.beginLayoutTransition(pollSettingsView);
				deletePollOptionBtn.setVisibility(View.VISIBLE);
				addPollOptionBtn.setVisibility(View.GONE);
			}
		}

		@Override
		public void onDragEnd(View view){
			if(pollOptions.size()>2){
//					UiUtils.beginLayoutTransition(pollSettingsView);
				deletePollOptionBtn.setVisibility(View.GONE);
				addPollOptionBtn.setVisibility(View.VISIBLE);
			}

			DraftPollOption dpo=(DraftPollOption) view.getTag();
			if(isOverDelete){
				pollPoof.setVisibility(View.VISIBLE);
				AnimatorSet set=new AnimatorSet();
				set.playTogether(
						ObjectAnimator.ofFloat(pollPoof, View.ALPHA, 0f, 0.7f, 1f, 0f),
						ObjectAnimator.ofFloat(pollPoof, View.SCALE_X, 1f, 4f),
						ObjectAnimator.ofFloat(pollPoof, View.SCALE_Y, 1f, 4f),
						ObjectAnimator.ofFloat(pollPoof, View.ROTATION, 0f, 60f)
				);
				set.setDuration(600);
				set.setInterpolator(CubicBezierInterpolator.DEFAULT);
				set.addListener(new AnimatorListenerAdapter(){
					@Override
					public void onAnimationEnd(Animator animation){
						pollPoof.setVisibility(View.INVISIBLE);
					}
				});
				set.start();
				removePollOption(dpo, true);
				if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.R){
					UiUtils.playVibrationEffectIfSupported(fragment.getActivity(), VibrationEffect.Composition.PRIMITIVE_QUICK_RISE);
				}
				return;
			}
			dpo.isOverDelete=false;
			updateOptionBorder(dpo);
			ReorderableLinearLayout.OnDragListener.super.onDragEnd(view);
			int color=UiUtils.getThemeColor(fragment.getActivity(), R.attr.colorM3OnSurface);
			ObjectAnimator anim=ObjectAnimator.ofArgb(dpo.edit, "backgroundColor", color & 0x29ffffff, color & 0xffffff);
			anim.setDuration(200);
			anim.setInterpolator(CubicBezierInterpolator.DEFAULT);
			anim.addListener(new AnimatorListenerAdapter(){
				@Override
				public void onAnimationEnd(Animator animation){
					fragment.mainLayout.setClipChildren(true);
				}
			});
			anim.start();
		}

		@Override
		public void onDragMove(View view){
			if(pollOptions.size()<3)
				return;
			DraftPollOption dpo=(DraftPollOption) view.getTag();
			// Yes, I don't like this either.
			float draggerX=view.getX()+dpo.dragger.getX()+pollOptionsView.getX();
			float deleteButtonX=pollSettingsView.getX()+deletePollOptionBtn.getX();
			rect1.set(deleteButtonX, pollOptionsView.getHeight(), deleteButtonX+deletePollOptionBtn.getWidth(), pollWrap.getHeight());
			rect2.set(draggerX, view.getY(), draggerX+dpo.dragger.getWidth(), view.getY()+view.getHeight());
			boolean newOverDelete=rect1.intersect(rect2);
			if(newOverDelete!=isOverDelete){
				if(deletionStateAnimator!=null)
					deletionStateAnimator.cancel();
				isOverDelete=newOverDelete;
				if(newOverDelete)
					view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
				dpo.isOverDelete=newOverDelete;
				updateOptionBorder(dpo);
				int errorContainer=UiUtils.getThemeColor(fragment.getActivity(), R.attr.colorM3ErrorContainer);
				int surface=UiUtils.getThemeColor(fragment.getActivity(), R.attr.colorM3Surface);
				AnimatorSet set=new AnimatorSet();
				set.playTogether(
						ObjectAnimator.ofFloat(view, View.ALPHA, newOverDelete ? .85f : 1),
						ObjectAnimator.ofArgb(view, "backgroundColor", newOverDelete ? surface : errorContainer, newOverDelete ? errorContainer : surface)
				);
				set.setDuration(150);
				set.setInterpolator(CubicBezierInterpolator.DEFAULT);
				deletionStateAnimator=set;
				set.addListener(new AnimatorListenerAdapter(){
					@Override
					public void onAnimationEnd(Animator animation){
						deletionStateAnimator=null;
					}
				});
				set.start();
			}
		}
	}
}
