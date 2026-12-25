package org.joinmastodon.android.fragments.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.LibreTranslateClient;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;

import java.util.List;

import me.grishka.appkit.utils.V;

/**
 * MAMMUT: Dedicated translation settings (Mammut Translate / custom LibreTranslate / visibility).
 */
public class SettingsTranslationFragment extends BaseSettingsFragment<Void>{
	private ListItem<Void> translationServiceItem;
	private CheckableListItem<Void> translateOpenedItem;

	@Override
	public void onCreate(Bundle savedInstanceState){
		super.onCreate(savedInstanceState);
		setTitle(R.string.settings_cat_translation);

		translationServiceItem=new ListItem<>(getString(R.string.mo_translation_service), getTranslationServiceValue(), R.drawable.ic_fluent_translate_24_regular, this::onTranslationServiceClick);
		translateOpenedItem=new CheckableListItem<>(R.string.sk_settings_translate_only_opened, 0, CheckableListItem.Style.SWITCH, GlobalUserPreferences.translateButtonOpenedOnly, R.drawable.ic_fluent_translate_24_regular, this::toggleCheckableItem);
		updateTranslateOpenedEnabledState();

		onDataLoaded(List.of(
				translationServiceItem,
				translateOpenedItem
		));
	}

	@Override
	protected void doLoadData(int offset, int count){}

	@Override
	protected void onHidden(){
		super.onHidden();
		GlobalUserPreferences.translateButtonOpenedOnly=translateOpenedItem.checked;
		GlobalUserPreferences.save();
		E.post(new StatusDisplaySettingsChangedEvent(accountID));
	}

	static boolean isTranslateOpenedEnabled(GlobalUserPreferences.TranslationService service){
		return service!=null && service!=GlobalUserPreferences.TranslationService.OFF;
	}

	private void updateTranslateOpenedEnabledState(){
		translateOpenedItem.isEnabled=isTranslateOpenedEnabled(GlobalUserPreferences.translationService);
	}

	private String getTranslationServiceValue(){
		return switch(GlobalUserPreferences.translationService){
			case MAMMUT -> getString(R.string.mo_translation_mammut);
			case CUSTOM -> getString(R.string.mo_translation_custom);
			default -> getString(R.string.mo_translation_off);
		};
	}

	private void onTranslationServiceClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		GlobalUserPreferences.TranslationService[] modes={
				GlobalUserPreferences.TranslationService.MAMMUT,
				GlobalUserPreferences.TranslationService.CUSTOM,
				GlobalUserPreferences.TranslationService.OFF};
		String[] labels={
				getString(R.string.mo_translation_mammut),
				getString(R.string.mo_translation_custom),
				getString(R.string.mo_translation_off)};
		int selected=0;
		for(int i=0;i<modes.length;i++)
			if(modes[i]==GlobalUserPreferences.translationService)
				selected=i;
		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.mo_translation_service)
				.setSupportingText(R.string.mo_translation_service_summary)
				.setSingleChoiceItems(labels, selected, (dlg, which)->{
					dlg.dismiss();
					if(modes[which]==GlobalUserPreferences.TranslationService.CUSTOM){
						// Custom only takes effect once a valid HTTPS URL is saved; cancelling keeps the prior mode.
						openCustomTranslationDialog();
					}else{
						GlobalUserPreferences.translationService=modes[which];
						GlobalUserPreferences.save();
						translationServiceItem.subtitle=getTranslationServiceValue();
						rebindItem(translationServiceItem);
						updateTranslateOpenedEnabledState();
						rebindItem(translateOpenedItem);
						E.post(new StatusDisplaySettingsChangedEvent(accountID));
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void openCustomTranslationDialog(){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout layout=new LinearLayout(ctx);
		layout.setOrientation(LinearLayout.VERTICAL);
		int pad=V.dp(24);
		layout.setPadding(pad, V.dp(12), pad, 0);
		EditText urlField=new EditText(ctx);
		urlField.setHint(R.string.mo_translation_url_hint);
		urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
		urlField.setText(GlobalUserPreferences.libreTranslateUrl);
		layout.addView(urlField);
		EditText keyField=new EditText(ctx);
		keyField.setHint(R.string.mo_translation_api_key_hint);
		keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		keyField.setText(GlobalUserPreferences.libreTranslateApiKey);
		layout.addView(keyField);
		AlertDialog dialog=new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.mo_translation_custom_title)
				.setSupportingText(R.string.mo_translation_custom_summary)
				.setView(layout)
				.setPositiveButton(R.string.save, null)
				.setNegativeButton(R.string.cancel, null)
				.show();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
			String candidate=urlField.getText().toString().trim();
			if(LibreTranslateClient.normalizeEndpoint(candidate)==null){
				urlField.setError(getString(R.string.mo_translation_url_invalid));
				return;
			}
			GlobalUserPreferences.libreTranslateUrl=candidate;
			GlobalUserPreferences.libreTranslateApiKey=keyField.getText().toString().trim();
			GlobalUserPreferences.translationService=GlobalUserPreferences.TranslationService.CUSTOM;
			GlobalUserPreferences.save();
			translationServiceItem.subtitle=getTranslationServiceValue();
			rebindItem(translationServiceItem);
			updateTranslateOpenedEnabledState();
			rebindItem(translateOpenedItem);
			E.post(new StatusDisplaySettingsChangedEvent(accountID));
			dialog.dismiss();
		});
	}
}
