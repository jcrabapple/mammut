package org.joinmastodon.android.ui.sheets;

import android.content.Context;
import android.view.View;

import org.joinmastodon.android.R;
import org.joinmastodon.android.model.Account;
import org.joinmastodon.android.ui.views.M3Switch;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import androidx.annotation.NonNull;

public class MuteAccountConfirmationSheet extends AccountRestrictionConfirmationSheet{
	public MuteAccountConfirmationSheet(@NonNull Context context, Account user, AtomicReference<Duration> muteDuration, AtomicBoolean hideNotifications, ConfirmCallback confirmCallback){
		super(context, user, confirmCallback);
		titleView.setText(R.string.mute_user_confirm_title);
		confirmBtn.setText(R.string.do_mute);
		secondaryBtn.setVisibility(View.GONE);
		icon.setImageResource(R.drawable.ic_volume_off_24px);
		subtitleView.setText(user.getDisplayUsername());
		addRow(R.drawable.ic_campaign_24px, R.string.user_wont_know_muted);
		addRow(R.drawable.ic_visibility_off_24px, R.string.user_can_still_see_your_posts);
		addRow(R.drawable.ic_alternate_email_24px, R.string.you_wont_see_user_mentions);
		addDurationRow(context, muteDuration);

		M3Switch hideNotificationsSwitch=new M3Switch(context);
		hideNotificationsSwitch.setChecked(hideNotifications.get());
		hideNotificationsSwitch.setContentDescription(context.getString(R.string.mute_hide_notifications));
		hideNotificationsSwitch.setOnCheckedChangeListener((buttonView, isChecked)->hideNotifications.set(isChecked));
		addRow(R.drawable.ic_fluent_alert_off_24_regular, R.string.mute_hide_notifications, hideNotificationsSwitch);
	}
}
