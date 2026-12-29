package org.joinmastodon.android.fragments.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.FediScrobbleClient;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;

import java.util.List;

import me.grishka.appkit.utils.V;

/**
 * MAMMUT: Dedicated FediScrobble settings (full parity with Solarium's FediScrobble Preferences).
 */
public class SettingsFediScrobbleFragment extends BaseSettingsFragment<Void>{
	private CheckableListItem<Void> enabledItem;
	private CheckableListItem<Void> showPostsItem;
	private CheckableListItem<Void> originalPostsOnlyItem;
	private CheckableListItem<Void> showProfilesItem;
	private CheckableListItem<Void> showArtworkItem;
	private CheckableListItem<Void> followingOnlyItem;
	private CheckableListItem<Void> requireVerifiedItem;
	private ListItem<Void> instanceItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.mo_settings_cat_fediscrobble);

		enabledItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_enabled, R.string.mo_settings_fediscrobble_enabled_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleEnabled, R.drawable.ic_fluent_music_note_2_24_regular, this::onMasterToggle);
		showPostsItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_show_posts, R.string.mo_settings_fediscrobble_show_posts_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleShowOnPosts, R.drawable.ic_fluent_timeline_24_regular, this::onShowPostsToggle);
		originalPostsOnlyItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_original_posts_only, R.string.mo_settings_fediscrobble_original_posts_only_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleOriginalPostsOnly, R.drawable.ic_fluent_edit_24_regular, this::onPreferenceToggle);
		showProfilesItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_show_profiles, R.string.mo_settings_fediscrobble_show_profiles_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleShowOnProfiles, R.drawable.ic_fluent_person_24_regular, this::onPreferenceToggle);
		showArtworkItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_show_artwork, R.string.mo_settings_fediscrobble_show_artwork_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleShowArtwork, R.drawable.ic_fluent_image_24_regular, this::onPreferenceToggle);
		followingOnlyItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_following_only, R.string.mo_settings_fediscrobble_following_only_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleFollowingOnly, R.drawable.ic_fluent_people_24_regular, this::onPreferenceToggle);
		requireVerifiedItem=new CheckableListItem<>(R.string.mo_settings_fediscrobble_require_verified, R.string.mo_settings_fediscrobble_require_verified_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.fediScrobbleRequireVerified, R.drawable.ic_fluent_checkmark_circle_24_regular, this::onPreferenceToggle);
		instanceItem=new ListItem<>(getString(R.string.mo_settings_fediscrobble_instance), getInstanceSummary(), R.drawable.ic_fluent_globe_24_regular, this::onInstanceClick);

		updateChildEnabledState();

		onDataLoaded(List.of(
				enabledItem,
				new SectionHeaderListItem(R.string.mo_settings_fediscrobble_section_display),
				showPostsItem,
				originalPostsOnlyItem,
				showProfilesItem,
				showArtworkItem,
				new SectionHeaderListItem(R.string.mo_settings_fediscrobble_section_privacy),
				followingOnlyItem,
				requireVerifiedItem,
				instanceItem
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onHidden(){
		super.onHidden();
		persistToggles();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	private void persistToggles(){
		GlobalUserPreferences.fediScrobbleEnabled=enabledItem.checked;
		GlobalUserPreferences.fediScrobbleShowOnPosts=showPostsItem.checked;
		GlobalUserPreferences.fediScrobbleOriginalPostsOnly=originalPostsOnlyItem.checked;
		GlobalUserPreferences.fediScrobbleShowOnProfiles=showProfilesItem.checked;
		GlobalUserPreferences.fediScrobbleShowArtwork=showArtworkItem.checked;
		GlobalUserPreferences.fediScrobbleFollowingOnly=followingOnlyItem.checked;
		GlobalUserPreferences.fediScrobbleRequireVerified=requireVerifiedItem.checked;
		GlobalUserPreferences.save();
	}

	private void onPreferenceToggle(ListItem<?> item){
		toggleCheckableItem(item);
		persistToggles();
	}

	private void onShowPostsToggle(ListItem<?> item){
		toggleCheckableItem(item);
		updateChildEnabledState();
		rebindItem(originalPostsOnlyItem);
		persistToggles();
	}

	private void onMasterToggle(ListItem<?> item){
		toggleCheckableItem(item);
		updateChildEnabledState();
		rebindItem(showPostsItem);
		rebindItem(originalPostsOnlyItem);
		rebindItem(showProfilesItem);
		rebindItem(showArtworkItem);
		rebindItem(followingOnlyItem);
		rebindItem(requireVerifiedItem);
		rebindItem(instanceItem);
		persistToggles();
	}

	private void updateChildEnabledState(){
		boolean enabled=enabledItem.checked;
		showPostsItem.isEnabled=enabled;
		originalPostsOnlyItem.isEnabled=enabled && showPostsItem.checked;
		showProfilesItem.isEnabled=enabled;
		showArtworkItem.isEnabled=enabled;
		followingOnlyItem.isEnabled=enabled;
		requireVerifiedItem.isEnabled=enabled;
		instanceItem.isEnabled=enabled;
	}

	enum InstanceSettingStatus{
		DEFAULT,
		CUSTOM_VALID,
		CUSTOM_INVALID
	}

	static final class InstanceSettingState{
		final InstanceSettingStatus status;
		@Nullable
		final String normalizedOrigin;
		final String rawValue;

		InstanceSettingState(InstanceSettingStatus status, @Nullable String normalizedOrigin, String rawValue){
			this.status=status;
			this.normalizedOrigin=normalizedOrigin;
			this.rawValue=rawValue;
		}
	}

	static InstanceSettingState resolveInstanceSetting(@Nullable String rawUrl){
		if(rawUrl==null)
			return new InstanceSettingState(InstanceSettingStatus.DEFAULT, null, "");
		String trimmed=rawUrl.trim();
		if(trimmed.isEmpty())
			return new InstanceSettingState(InstanceSettingStatus.DEFAULT, null, "");
		String normalized=FediScrobbleClient.normalizeOrigin(trimmed);
		if(normalized!=null)
			return new InstanceSettingState(InstanceSettingStatus.CUSTOM_VALID, normalized, trimmed);
		return new InstanceSettingState(InstanceSettingStatus.CUSTOM_INVALID, null, trimmed);
	}

	private String getInstanceSummary(){
		InstanceSettingState state=resolveInstanceSetting(GlobalUserPreferences.fediScrobbleUrl);
		return switch(state.status){
			case DEFAULT -> getString(R.string.mo_settings_fediscrobble_instance_default);
			case CUSTOM_VALID -> state.normalizedOrigin;
			case CUSTOM_INVALID -> getString(R.string.mo_settings_fediscrobble_instance_ignored_summary, state.rawValue);
		};
	}

	private void onInstanceClick(ListItem<?> item){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout wrap=new LinearLayout(ctx);
		wrap.setOrientation(LinearLayout.VERTICAL);
		wrap.setPadding(V.dp(24), V.dp(8), V.dp(24), 0);

		EditText urlInput=new EditText(ctx);
		urlInput.setHint(R.string.mo_settings_fediscrobble_instance_hint);
		urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
		urlInput.setSingleLine(true);
		urlInput.setText(GlobalUserPreferences.fediScrobbleUrl);
		if(resolveInstanceSetting(GlobalUserPreferences.fediScrobbleUrl).status==InstanceSettingStatus.CUSTOM_INVALID)
			urlInput.setError(getString(R.string.mo_settings_fediscrobble_instance_invalid));
		wrap.addView(urlInput);

		AlertDialog dlg=new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.mo_settings_fediscrobble_instance)
				.setMessage(R.string.mo_settings_fediscrobble_instance_dialog_message)
				.setView(wrap)
				.setPositiveButton(R.string.save, null)
				.setNeutralButton(R.string.mo_settings_fediscrobble_instance_reset, (d, w)->{
					GlobalUserPreferences.fediScrobbleUrl="";
					GlobalUserPreferences.save();
					FediScrobbleClient.clearCaches();
					instanceItem.subtitle=getInstanceSummary();
					rebindItem(instanceItem);
					E.post(new StatusDisplaySettingsChangedEvent(accountID));
				})
				.setNegativeButton(R.string.cancel, null)
				.create();
		dlg.setOnShowListener(d->{
			Button positive=dlg.getButton(AlertDialog.BUTTON_POSITIVE);
			if(positive==null)
				return;
			positive.setOnClickListener(v->{
				String raw=urlInput.getText()==null ? "" : urlInput.getText().toString().trim();
				if(raw.isEmpty()){
					GlobalUserPreferences.fediScrobbleUrl="";
					GlobalUserPreferences.save();
					FediScrobbleClient.clearCaches();
					instanceItem.subtitle=getInstanceSummary();
					rebindItem(instanceItem);
					E.post(new StatusDisplaySettingsChangedEvent(accountID));
					dlg.dismiss();
					return;
				}
				String normalized=FediScrobbleClient.normalizeOrigin(raw);
				if(normalized==null){
					urlInput.setError(getString(R.string.mo_settings_fediscrobble_instance_invalid));
					return;
				}
				GlobalUserPreferences.fediScrobbleUrl=normalized;
				GlobalUserPreferences.save();
				FediScrobbleClient.clearCaches();
				instanceItem.subtitle=getInstanceSummary();
				rebindItem(instanceItem);
				E.post(new StatusDisplaySettingsChangedEvent(accountID));
				dlg.dismiss();
			});
		});
		dlg.show();
	}
}
