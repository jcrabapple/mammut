package org.joinmastodon.android.fragments.settings;

import android.os.Bundle;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;

import java.util.List;
import java.util.stream.IntStream;

import androidx.annotation.StringRes;

/**
 * MAMMUT: App-wide posting habits, reply defaults, action confirmations, and tactile feedback.
 */
public class SettingsBehaviorFragment extends BaseSettingsFragment<Void>{
	private ListItem<Void> prefixRepliesItem;
	private CheckableListItem<Void> composeActionsAtBottomItem, unlistedRepliesItem, mentionRebloggerAutomaticallyItem;
	private CheckableListItem<Void> confirmUnfollowItem, confirmBoostItem, confirmDeleteItem, hapticFeedbackItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_posting);

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_section_composing),
				composeActionsAtBottomItem=new CheckableListItem<>(R.string.settings_compose_actions_at_bottom, R.string.settings_compose_actions_at_bottom_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.composeActionsAtBottom, R.drawable.ic_fluent_send_24_regular, this::toggleCheckableItem),
				unlistedRepliesItem=new CheckableListItem<>(R.string.mo_change_default_reply_visibility_to_unlisted, R.string.mo_setting_default_reply_privacy_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.defaultToUnlistedReplies, R.drawable.ic_fluent_lock_open_24_regular, this::toggleCheckableItem),
				prefixRepliesItem=new ListItem<>(R.string.sk_settings_prefix_reply_cw_with_re, getPrefixWithRepliesString(), R.drawable.ic_fluent_arrow_reply_24_regular, this::onPrefixRepliesClick),
				mentionRebloggerAutomaticallyItem=new CheckableListItem<>(R.string.mo_mention_reblogger_automatically, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.mentionRebloggerAutomatically, R.drawable.ic_fluent_comment_mention_24_regular, this::toggleCheckableItem),

				new SectionHeaderListItem(R.string.settings_section_confirmations),
				confirmUnfollowItem=new CheckableListItem<>(R.string.settings_confirm_unfollow, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.confirmUnfollow, R.drawable.ic_person_remove_24px, this::toggleCheckableItem),
				confirmBoostItem=new CheckableListItem<>(R.string.settings_confirm_boost, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.confirmBoost, R.drawable.ic_repeat_24px, this::toggleCheckableItem),
				confirmDeleteItem=new CheckableListItem<>(R.string.settings_confirm_delete_post, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.confirmDeletePost, R.drawable.ic_delete_24px, this::toggleCheckableItem),
				hapticFeedbackItem=new CheckableListItem<>(R.string.mo_haptic_feedback, R.string.mo_setting_haptic_feedback_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.hapticFeedback, R.drawable.ic_fluent_phone_vibrate_24_regular, this::toggleCheckableItem)
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onHidden(){
		super.onHidden();
		GlobalUserPreferences.composeActionsAtBottom=composeActionsAtBottomItem.checked;
		GlobalUserPreferences.defaultToUnlistedReplies=unlistedRepliesItem.checked;
		GlobalUserPreferences.mentionRebloggerAutomatically=mentionRebloggerAutomaticallyItem.checked;
		GlobalUserPreferences.confirmUnfollow=confirmUnfollowItem.checked;
		GlobalUserPreferences.confirmBoost=confirmBoostItem.checked;
		GlobalUserPreferences.confirmDeletePost=confirmDeleteItem.checked;
		GlobalUserPreferences.hapticFeedback=hapticFeedbackItem.checked;
		GlobalUserPreferences.save();
	}

	private @StringRes int getPrefixWithRepliesString(){
		return switch(GlobalUserPreferences.prefixReplies){
			case NEVER -> R.string.sk_settings_prefix_replies_never;
			case ALWAYS -> R.string.sk_settings_prefix_replies_always;
			case TO_OTHERS -> R.string.sk_settings_prefix_replies_to_others;
		};
	}

	private void onPrefixRepliesClick(ListItem<?> item_){
		int selected=GlobalUserPreferences.prefixReplies.ordinal();
		new M3AlertDialogBuilder(getActivity())
				.setTitle(R.string.sk_settings_prefix_reply_cw_with_re)
				.setSingleChoiceItems((String[]) IntStream.of(R.string.sk_settings_prefix_replies_never, R.string.sk_settings_prefix_replies_always, R.string.sk_settings_prefix_replies_to_others).mapToObj(this::getString).toArray(String[]::new),
						selected, (dlg, which)->{
							GlobalUserPreferences.prefixReplies=GlobalUserPreferences.PrefixRepliesMode.values()[which];
							GlobalUserPreferences.save();
							prefixRepliesItem.subtitleRes=getPrefixWithRepliesString();
							rebindItem(prefixRepliesItem);
							dlg.dismiss();
						})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}
}
