package org.joinmastodon.android.fragments.settings;

import android.os.Bundle;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;

import java.util.List;

/**
 * MAMMUT: App-wide media display, playback, and image description (Caption Track) settings.
 */
public class SettingsMediaFragment extends BaseSettingsFragment<Void>{
	private CheckableListItem<Void> inlineAltTextItem, altIndicatorItem, noAltIndicatorItem, altTextRemindersItem;
	private CheckableListItem<Void> showMediaPreviewItem, hideSensitiveMediaItem, playGifsItem, overlayMediaItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_media);

		onDataLoaded(List.of(
				new SectionHeaderListItem(R.string.settings_section_captions),
				inlineAltTextItem=new CheckableListItem<>(R.string.sk_settings_inline_alt_text, R.string.sk_settings_inline_alt_text_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showInlineAltText, R.drawable.ic_fluent_scan_text_24_regular, this::toggleCheckableItem),
				altIndicatorItem=new CheckableListItem<>(R.string.sk_settings_show_alt_indicator, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showAltIndicator, R.drawable.ic_fluent_scan_text_24_regular, this::toggleCheckableItem),
				noAltIndicatorItem=new CheckableListItem<>(R.string.sk_settings_show_no_alt_indicator, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showNoAltIndicator, R.drawable.ic_fluent_important_24_regular, this::toggleCheckableItem),
				altTextRemindersItem=new CheckableListItem<>(R.string.settings_alt_text_reminders, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.altTextReminders, R.drawable.ic_alt_24px, this::toggleCheckableItem),

				new SectionHeaderListItem(R.string.settings_section_media_playback),
				showMediaPreviewItem=new CheckableListItem<>(R.string.mo_show_media_preview, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.showMediaPreview, R.drawable.ic_fluent_image_24_regular, this::toggleCheckableItem),
				hideSensitiveMediaItem=new CheckableListItem<>(R.string.settings_hide_sensitive_media, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.hideSensitiveMedia, R.drawable.ic_no_adult_content_24px, this::toggleCheckableItem),
				playGifsItem=new CheckableListItem<>(R.string.settings_gif, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.playGifs, R.drawable.ic_animation_24px, this::toggleCheckableItem),
				overlayMediaItem=new CheckableListItem<>(R.string.sk_settings_continues_playback, R.string.sk_settings_continues_playback_summary, CheckableListItem.Style.SWITCH, GlobalUserPreferences.overlayMedia, R.drawable.ic_fluent_play_circle_hint_24_regular, this::toggleCheckableItem)
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onHidden(){
		super.onHidden();
		GlobalUserPreferences.showInlineAltText=inlineAltTextItem.checked;
		GlobalUserPreferences.showAltIndicator=altIndicatorItem.checked;
		GlobalUserPreferences.showNoAltIndicator=noAltIndicatorItem.checked;
		GlobalUserPreferences.altTextReminders=altTextRemindersItem.checked;
		GlobalUserPreferences.showMediaPreview=showMediaPreviewItem.checked;
		GlobalUserPreferences.hideSensitiveMedia=hideSensitiveMediaItem.checked;
		GlobalUserPreferences.playGifs=playGifsItem.checked;
		GlobalUserPreferences.overlayMedia=overlayMediaItem.checked;
		GlobalUserPreferences.save();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}
}
