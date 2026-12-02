package org.joinmastodon.android.fragments.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.joinmastodon.android.E;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.R;
import org.joinmastodon.android.api.AltTextGeneratorClient;
import org.joinmastodon.android.api.MastodonErrorResponse;
import org.joinmastodon.android.events.StatusDisplaySettingsChangedEvent;
import org.joinmastodon.android.model.viewmodel.CheckableListItem;
import org.joinmastodon.android.model.viewmodel.ListItem;
import org.joinmastodon.android.model.viewmodel.SectionHeaderListItem;
import org.joinmastodon.android.ui.M3AlertDialogBuilder;

import java.util.List;

import me.grishka.appkit.api.Callback;
import me.grishka.appkit.api.ErrorResponse;
import me.grishka.appkit.utils.V;

/**
 * MAMMUT: App-wide media display, playback, image description (Caption Track),
 * and OpenAI-compatible AI alt text generation settings.
 */
public class SettingsMediaFragment extends BaseSettingsFragment<Void>{
	private CheckableListItem<Void> inlineAltTextItem, altIndicatorItem, noAltIndicatorItem, altTextRemindersItem;
	private ListItem<Void> aiApiUrlItem, aiApiKeyItem, aiTestItem, aiModelItem, aiPromptItem;
	private CheckableListItem<Void> showMediaPreviewItem, hideSensitiveMediaItem, playGifsItem, overlayMediaItem;

	private AltTextGeneratorClient.Handle testHandle;
	private AltTextGeneratorClient.ModelsResult fetchedModels;
	private boolean testingConnection;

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

				new SectionHeaderListItem(R.string.settings_section_alt_text_gen),
				aiApiUrlItem=new ListItem<>(getString(R.string.alt_text_gen_api_url), getApiUrlSubtitle(), R.drawable.ic_fluent_link_24_regular, this::onApiUrlClick),
				aiApiKeyItem=new ListItem<>(getString(R.string.alt_text_gen_api_key), getApiKeySubtitle(), R.drawable.ic_fluent_key_24_regular, this::onApiKeyClick),
				aiTestItem=new ListItem<>(getString(R.string.alt_text_gen_test), getString(R.string.alt_text_gen_test_summary), R.drawable.ic_fluent_cloud_checkmark_24_regular, this::onTestConnectionClick),
				aiModelItem=new ListItem<>(getString(R.string.alt_text_gen_model), getModelSubtitle(), R.drawable.ic_fluent_sparkle_24_regular, this::onModelClick),
				aiPromptItem=new ListItem<>(getString(R.string.alt_text_gen_prompt), getPromptSubtitle(), R.drawable.ic_fluent_chat_sparkle_24_regular, this::onPromptClick),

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

	@Override
	public void onDestroy(){
		super.onDestroy();
		if(testHandle!=null){
			testHandle.cancel();
			testHandle=null;
		}
	}

	private String getApiUrlSubtitle(){
		return TextUtils.isEmpty(GlobalUserPreferences.aiAltTextApiUrl)
				? getString(R.string.alt_text_gen_not_configured)
				: GlobalUserPreferences.aiAltTextApiUrl;
	}

	private String getApiKeySubtitle(){
		String masked=AltTextGeneratorClient.maskApiKey(GlobalUserPreferences.aiAltTextApiKey);
		return masked.isEmpty() ? getString(R.string.alt_text_gen_api_key_not_set) : masked;
	}

	private String getModelSubtitle(){
		return TextUtils.isEmpty(GlobalUserPreferences.aiAltTextModel)
				? getString(R.string.alt_text_gen_model_not_selected)
				: GlobalUserPreferences.aiAltTextModel;
	}

	private String getPromptSubtitle(){
		return switch(GlobalUserPreferences.aiAltTextPromptStyle){
			case CONCISE -> getString(R.string.alt_text_gen_prompt_concise);
			case DETAILED -> getString(R.string.alt_text_gen_prompt_detailed);
			case CUSTOM -> {
				String custom=GlobalUserPreferences.aiAltTextCustomPrompt==null ? "" : GlobalUserPreferences.aiAltTextCustomPrompt.trim();
				if(custom.isEmpty())
					yield getString(R.string.alt_text_gen_prompt_custom);
				String singleLine=custom.replaceAll("\\s+", " ");
				if(singleLine.length()>48)
					singleLine=singleLine.substring(0, 47)+"…";
				yield getString(R.string.alt_text_gen_prompt_custom_preview, singleLine);
			}
			default -> getString(R.string.alt_text_gen_prompt_default);
		};
	}

	private void onPromptClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		GlobalUserPreferences.AltTextPromptStyle[] styles={
				GlobalUserPreferences.AltTextPromptStyle.DEFAULT,
				GlobalUserPreferences.AltTextPromptStyle.CONCISE,
				GlobalUserPreferences.AltTextPromptStyle.DETAILED,
				GlobalUserPreferences.AltTextPromptStyle.CUSTOM
		};
		String[] labels={
				getString(R.string.alt_text_gen_prompt_default),
				getString(R.string.alt_text_gen_prompt_concise),
				getString(R.string.alt_text_gen_prompt_detailed),
				getString(R.string.alt_text_gen_prompt_custom)
		};
		int selected=0;
		for(int i=0;i<styles.length;i++){
			if(styles[i]==GlobalUserPreferences.aiAltTextPromptStyle){
				selected=i;
				break;
			}
		}
		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.alt_text_gen_prompt)
				.setSupportingText(R.string.alt_text_gen_prompt_summary)
				.setSingleChoiceItems(labels, selected, (dlg, which)->{
					dlg.dismiss();
					if(styles[which]==GlobalUserPreferences.AltTextPromptStyle.CUSTOM){
						openCustomPromptDialog();
					}else{
						GlobalUserPreferences.aiAltTextPromptStyle=styles[which];
						GlobalUserPreferences.save();
						aiPromptItem.subtitle=getPromptSubtitle();
						rebindItem(aiPromptItem);
					}
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void openCustomPromptDialog(){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout layout=createDialogInputContainer(ctx);
		EditText promptField=new EditText(ctx);
		promptField.setHint(R.string.alt_text_gen_prompt_custom_hint);
		promptField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
		promptField.setMinLines(3);
		promptField.setMaxLines(8);
		promptField.setText(GlobalUserPreferences.aiAltTextCustomPrompt);
		promptField.setSelection(promptField.getText().length());
		layout.addView(promptField);

		AlertDialog dialog=new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.alt_text_gen_prompt_custom_title)
				.setSupportingText(R.string.alt_text_gen_prompt_custom_summary)
				.setView(layout)
				.setPositiveButton(R.string.save, null)
				.setNegativeButton(R.string.cancel, null)
				.show();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
			String prompt=promptField.getText().toString().trim();
			if(prompt.isEmpty()){
				promptField.setError(getString(R.string.alt_text_gen_prompt_custom_empty));
				return;
			}
			GlobalUserPreferences.aiAltTextCustomPrompt=prompt;
			GlobalUserPreferences.aiAltTextPromptStyle=GlobalUserPreferences.AltTextPromptStyle.CUSTOM;
			GlobalUserPreferences.save();
			aiPromptItem.subtitle=getPromptSubtitle();
			rebindItem(aiPromptItem);
			dialog.dismiss();
		});
	}

	private void resetFetchedModels(){
		fetchedModels=null;
		if(!testingConnection && aiTestItem!=null){
			aiTestItem.subtitle=getString(R.string.alt_text_gen_test_summary);
			rebindItem(aiTestItem);
		}
	}

	private void onApiUrlClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout layout=createDialogInputContainer(ctx);
		EditText urlField=new EditText(ctx);
		urlField.setHint(R.string.alt_text_gen_api_url_hint);
		urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
		urlField.setSingleLine(true);
		urlField.setText(GlobalUserPreferences.aiAltTextApiUrl);
		urlField.setSelection(urlField.getText().length());
		layout.addView(urlField);

		AlertDialog.Builder builder=new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.alt_text_gen_api_url)
				.setSupportingText(R.string.alt_text_gen_api_url_summary)
				.setView(layout)
				.setPositiveButton(R.string.save, null)
				.setNegativeButton(R.string.cancel, null);
		if(!TextUtils.isEmpty(GlobalUserPreferences.aiAltTextApiUrl)){
			builder.setNeutralButton(R.string.alt_text_gen_clear, (d, w)->{
				GlobalUserPreferences.aiAltTextApiUrl="";
				GlobalUserPreferences.aiAltTextModel="";
				GlobalUserPreferences.save();
				aiApiUrlItem.subtitle=getApiUrlSubtitle();
				aiModelItem.subtitle=getModelSubtitle();
				rebindItem(aiApiUrlItem);
				rebindItem(aiModelItem);
				resetFetchedModels();
			});
		}
		AlertDialog dialog=builder.show();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
			String candidate=urlField.getText().toString().trim();
			if(candidate.isEmpty()){
				GlobalUserPreferences.aiAltTextApiUrl="";
				GlobalUserPreferences.aiAltTextModel="";
				GlobalUserPreferences.save();
				aiApiUrlItem.subtitle=getApiUrlSubtitle();
				aiModelItem.subtitle=getModelSubtitle();
				rebindItem(aiApiUrlItem);
				rebindItem(aiModelItem);
				resetFetchedModels();
				dialog.dismiss();
				return;
			}
			String normalized=AltTextGeneratorClient.normalizeBaseUrl(candidate);
			if(normalized==null){
				urlField.setError(getString(R.string.alt_text_gen_api_url_invalid));
				return;
			}
			boolean changed=!normalized.equals(GlobalUserPreferences.aiAltTextApiUrl);
			GlobalUserPreferences.aiAltTextApiUrl=normalized;
			GlobalUserPreferences.save();
			aiApiUrlItem.subtitle=getApiUrlSubtitle();
			rebindItem(aiApiUrlItem);
			if(changed)
				resetFetchedModels();
			dialog.dismiss();
		});
	}

	private void onApiKeyClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout layout=createDialogInputContainer(ctx);
		EditText keyField=new EditText(ctx);
		keyField.setHint(R.string.alt_text_gen_api_key_hint);
		keyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		keyField.setSingleLine(true);
		keyField.setText(GlobalUserPreferences.aiAltTextApiKey);
		keyField.setSelection(keyField.getText().length());
		layout.addView(keyField);

		AlertDialog.Builder builder=new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.alt_text_gen_api_key)
				.setSupportingText(R.string.alt_text_gen_api_key_summary)
				.setView(layout)
				.setPositiveButton(R.string.save, (d, w)->{
					String newKey=keyField.getText().toString().trim();
					boolean changed=!newKey.equals(GlobalUserPreferences.aiAltTextApiKey);
					GlobalUserPreferences.aiAltTextApiKey=newKey;
					GlobalUserPreferences.save();
					aiApiKeyItem.subtitle=getApiKeySubtitle();
					rebindItem(aiApiKeyItem);
					if(changed)
						resetFetchedModels();
				})
				.setNegativeButton(R.string.cancel, null);
		if(!TextUtils.isEmpty(GlobalUserPreferences.aiAltTextApiKey)){
			builder.setNeutralButton(R.string.alt_text_gen_clear, (d, w)->{
				GlobalUserPreferences.aiAltTextApiKey="";
				GlobalUserPreferences.save();
				aiApiKeyItem.subtitle=getApiKeySubtitle();
				rebindItem(aiApiKeyItem);
				resetFetchedModels();
			});
		}
		builder.show();
	}

	private void onTestConnectionClick(ListItem<?> item_){
		runConnectionTest(true);
	}

	private void onModelClick(ListItem<?> item_){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		if(fetchedModels!=null){
			if(!fetchedModels.visionModels.isEmpty()){
				openModelPickerDialog(fetchedModels.visionModels, R.string.alt_text_gen_model_picker_title);
			}else if(!fetchedModels.allModels.isEmpty()){
				openModelPickerDialog(fetchedModels.allModels, R.string.alt_text_gen_model_all_picker_title);
			}else{
				openManualModelDialog();
			}
			return;
		}
		if(!AltTextGeneratorClient.hasValidEndpoint(GlobalUserPreferences.aiAltTextApiUrl)){
			new M3AlertDialogBuilder(ctx)
					.setTitle(R.string.alt_text_gen_model)
					.setMessage(R.string.alt_text_gen_need_url)
					.setPositiveButton(R.string.ok, null)
					.show();
			return;
		}
		runConnectionTest(true);
	}

	private void runConnectionTest(boolean openPickerOnSuccess){
		Context ctx=getActivity();
		if(ctx==null || testingConnection)
			return;
		if(!AltTextGeneratorClient.hasValidEndpoint(GlobalUserPreferences.aiAltTextApiUrl)){
			new M3AlertDialogBuilder(ctx)
					.setTitle(R.string.alt_text_gen_test_failed_title)
					.setMessage(R.string.alt_text_gen_need_url)
					.setPositiveButton(R.string.ok, null)
					.show();
			return;
		}
		if(testHandle!=null)
			testHandle.cancel();
		testingConnection=true;
		aiTestItem.subtitle=getString(R.string.alt_text_gen_testing);
		rebindItem(aiTestItem);

		testHandle=AltTextGeneratorClient.fetchVisionModels(
				GlobalUserPreferences.aiAltTextApiUrl,
				GlobalUserPreferences.aiAltTextApiKey,
				new Callback<>(){
					@Override
					public void onSuccess(AltTextGeneratorClient.ModelsResult result){
						testingConnection=false;
						testHandle=null;
						fetchedModels=result;
						Context activity=getActivity();
						if(activity==null)
							return;
						int visionCount=result.visionModels.size();
						String status=getResources().getQuantityString(R.plurals.alt_text_gen_models_loaded, visionCount, visionCount);
						aiTestItem.subtitle=status;
						rebindItem(aiTestItem);
						if(!openPickerOnSuccess)
							return;
						if(visionCount>0){
							Toast.makeText(activity, status, Toast.LENGTH_SHORT).show();
							openModelPickerDialog(result.visionModels, R.string.alt_text_gen_model_picker_title);
						}else if(!result.allModels.isEmpty()){
							new M3AlertDialogBuilder(activity)
									.setTitle(R.string.alt_text_gen_no_vision_models_title)
									.setMessage(getString(R.string.alt_text_gen_no_vision_models_body, result.totalCount))
									.setPositiveButton(R.string.alt_text_gen_show_all_models, (d, w)->openModelPickerDialog(result.allModels, R.string.alt_text_gen_model_all_picker_title))
									.setNeutralButton(R.string.alt_text_gen_model_manual, (d, w)->openManualModelDialog())
									.setNegativeButton(R.string.cancel, null)
									.show();
						}else{
							new M3AlertDialogBuilder(activity)
									.setTitle(R.string.alt_text_gen_no_vision_models_title)
									.setMessage(R.string.alt_text_gen_no_models_body)
									.setPositiveButton(R.string.alt_text_gen_model_manual, (d, w)->openManualModelDialog())
									.setNegativeButton(R.string.ok, null)
									.show();
						}
					}

					@Override
					public void onError(ErrorResponse error){
						testingConnection=false;
						testHandle=null;
						Context activity=getActivity();
						if(activity==null)
							return;
						String msg=extractErrorText(error);
						aiTestItem.subtitle=getString(R.string.alt_text_gen_test_failed_summary, msg);
						rebindItem(aiTestItem);
						new M3AlertDialogBuilder(activity)
								.setTitle(R.string.alt_text_gen_test_failed_title)
								.setMessage(msg)
								.setPositiveButton(R.string.ok, null)
								.show();
					}
				});
	}

	private void openModelPickerDialog(List<String> models, int titleRes){
		Context ctx=getActivity();
		if(ctx==null || models.isEmpty())
			return;
		String[] items=models.toArray(new String[0]);
		int selected=-1;
		for(int i=0;i<items.length;i++){
			if(items[i].equals(GlobalUserPreferences.aiAltTextModel)){
				selected=i;
				break;
			}
		}
		new M3AlertDialogBuilder(ctx)
				.setTitle(titleRes)
				.setSingleChoiceItems(items, selected, (dlg, which)->{
					GlobalUserPreferences.aiAltTextModel=items[which];
					GlobalUserPreferences.save();
					aiModelItem.subtitle=getModelSubtitle();
					rebindItem(aiModelItem);
					dlg.dismiss();
				})
				.setNeutralButton(R.string.alt_text_gen_model_manual, (d, w)->openManualModelDialog())
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private void openManualModelDialog(){
		Context ctx=getActivity();
		if(ctx==null)
			return;
		LinearLayout layout=createDialogInputContainer(ctx);
		EditText modelField=new EditText(ctx);
		modelField.setHint(R.string.alt_text_gen_model_manual_hint);
		modelField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
		modelField.setSingleLine(true);
		modelField.setText(GlobalUserPreferences.aiAltTextModel);
		modelField.setSelection(modelField.getText().length());
		layout.addView(modelField);

		new M3AlertDialogBuilder(ctx)
				.setTitle(R.string.alt_text_gen_model_manual_title)
				.setView(layout)
				.setPositiveButton(R.string.save, (d, w)->{
					GlobalUserPreferences.aiAltTextModel=modelField.getText().toString().trim();
					GlobalUserPreferences.save();
					aiModelItem.subtitle=getModelSubtitle();
					rebindItem(aiModelItem);
				})
				.setNegativeButton(R.string.cancel, null)
				.show();
	}

	private static LinearLayout createDialogInputContainer(Context ctx){
		LinearLayout layout=new LinearLayout(ctx);
		layout.setOrientation(LinearLayout.VERTICAL);
		int pad=V.dp(24);
		layout.setPadding(pad, V.dp(12), pad, 0);
		return layout;
	}

	private static String extractErrorText(ErrorResponse error){
		if(error instanceof MastodonErrorResponse mer && !TextUtils.isEmpty(mer.error))
			return mer.error;
		return "Unknown error";
	}
}
