package org.joinmastodon.android.api;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.util.Base64;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.BuildConfig;
import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.ui.utils.ImageDescriptionMetadata;
import org.joinmastodon.android.ui.utils.UiUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;
import me.grishka.appkit.api.Callback;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * MAMMUT: OpenAI-compatible vision client for AI-generated image alt text.
 *
 * Pure URL normalization, vision-model filtering, payload construction, response parsing,
 * and error extraction are Android-free and unit-tested directly on the JVM. Network and
 * image encoding run off the main thread and deliver callbacks on the UI thread via
 * {@link UiUtils#runOnUiThread(Runnable)}.
 */
public class AltTextGeneratorClient{
	private static final String TAG="AltTextGeneratorClient";
	private static final Gson GSON=new Gson();
	private static final MediaType JSON=MediaType.get("application/json; charset=utf-8");

	/** OpenRouter's /v1/models catalog can exceed 1.5 MB; keep a generous but bounded cap. */
	static final int MAX_MODELS_RESPONSE_BYTES=4*1024*1024;
	static final int MAX_CHAT_RESPONSE_BYTES=256*1024;
	private static final int MAX_IMAGE_DIMENSION=1024;
	private static final int JPEG_QUALITY=82;
	private static final int MAX_ERROR_MESSAGE_LENGTH=320;
	private static final int READ_TIMEOUT_SECONDS=90;

	public static final String DEFAULT_SYSTEM_PROMPT=
			"You write concise, objective, screen-reader-friendly alt text for images posted on social media. "
					+"Describe the important visual details and transcribe any clearly legible text. "
					+"Do not start with phrases like \"Image of\" or \"Photo of\". "
					+"Output only the alt text, under 1400 characters.";

	public static final String CONCISE_SYSTEM_PROMPT=
			"You write brief, objective, screen-reader-friendly alt text for images posted on social media. "
					+"Keep it short: summarize only the main subject and any essential visible text in 1 to 2 short sentences. "
					+"Do not start with phrases like \"Image of\" or \"Photo of\". "
					+"Output only the alt text, under 280 characters.";

	public static final String DETAILED_SYSTEM_PROMPT=
			"You write thorough, objective, screen-reader-friendly alt text for images posted on social media. "
					+"Describe the main subjects, setting, layout, notable colors and expressions, and transcribe all clearly legible text. "
					+"Do not start with phrases like \"Image of\" or \"Photo of\". "
					+"Output only the alt text, under 1400 characters.";

	private static final String[] NON_VISION_SUBSTRINGS={
			"whisper", "tts", "dall-e", "dalle", "gpt-image", "imagen",
			"embedding", "embed", "moderation", "babbage", "davinci", "curie", "ada",
			"realtime", "transcribe", "audio", "sora", "codex", "gpt-3.5",
			"rerank", "flux", "stable-diffusion", "sdxl", "sd3", "veo", "lyria", "chirp",
			"search-preview", "o1-mini"
	};

	private static final String[] KNOWN_VISION_PATTERNS={
			"gpt-4o", "chatgpt-4o", "gpt-4.1", "gpt-4.5", "gpt-4-vision", "gpt-4-turbo", "gpt-5",
			"claude-3", "claude-4", "claude-sonnet-4", "claude-opus-4", "claude-haiku-4",
			"gemini-1.5", "gemini-2", "gemini-2.5", "gemini-3",
			"llama-3.2-11b", "llama-3.2-90b", "llama-4",
			"pixtral", "mistral-small-3.1", "mistral-small-3.2", "mistral-medium-3",
			"qwen-vl", "qwen2-vl", "qwen2.5-vl", "qwen3-vl", "qvq",
			"llava", "bakllava", "moondream", "minicpm-v", "internvl", "cogvlm",
			"glm-4v", "glm-4.5v", "grok-2-vision", "grok-3", "grok-4",
			"nova-lite", "nova-pro", "nova-premier",
			"kimi-vl", "aya-vision", "phi-3.5-vision", "phi-4-multimodal",
			"vision", "-vl", "_vl", "/vl", "multimodal"
	};

	private AltTextGeneratorClient(){}

	/** Cancellable handle covering both background image encoding and the in-flight HTTP call. */
	public static final class Handle{
		private boolean canceled;
		private Call currentCall;

		public boolean isCanceled(){
			synchronized(this){
				return canceled;
			}
		}

		boolean attach(Call call){
			synchronized(this){
				if(canceled)
					return false;
				currentCall=call;
				return true;
			}
		}

		public void cancel(){
			Call toCancel;
			synchronized(this){
				canceled=true;
				toCancel=currentCall;
				currentCall=null;
			}
			if(toCancel!=null)
				toCancel.cancel();
		}
	}

	/** Parsed result of {@code GET /models}. */
	public static final class ModelsResult{
		public final List<String> visionModels;
		public final List<String> allModels;
		public final int totalCount;

		public ModelsResult(List<String> visionModels, List<String> allModels, int totalCount){
			this.visionModels=Collections.unmodifiableList(visionModels);
			this.allModels=Collections.unmodifiableList(allModels);
			this.totalCount=totalCount;
		}
	}

	/** True when both a valid HTTPS API URL and a model ID are configured. */
	public static boolean isConfigured(@Nullable String apiUrl, @Nullable String apiKey, @Nullable String model){
		return normalizeBaseUrl(apiUrl)!=null && model!=null && !model.trim().isEmpty();
	}

	/** True when at least a valid HTTPS API URL is saved (even if a model has not been chosen yet). */
	public static boolean hasValidEndpoint(@Nullable String apiUrl){
		return normalizeBaseUrl(apiUrl)!=null;
	}

	/**
	 * Normalize a user-entered OpenAI-compatible API URL into a base URL suitable for appending
	 * {@code /models} and {@code /chat/completions}.
	 *
	 * <ul>
	 *   <li>Strictly requires HTTPS with no embedded credentials, query string, or fragment.</li>
	 *   <li>Strips trailing {@code /chat/completions} or {@code /models} if pasted directly.</li>
	 *   <li>Appends {@code /v1} when the user enters a bare origin (e.g. {@code https://api.openai.com}).</li>
	 *   <li>Preserves custom versioned paths (e.g. {@code https://openrouter.ai/api/v1} or {@code https://generativelanguage.googleapis.com/v1beta/openai}).</li>
	 * </ul>
	 */
	@Nullable
	public static String normalizeBaseUrl(@Nullable String url){
		if(url==null)
			return null;
		String u=url.trim();
		if(!u.regionMatches(true, 0, "https://", 0, 8))
			return null;
		while(u.endsWith("/"))
			u=u.substring(0, u.length()-1);
		if(u.length()<=8)
			return null;
		HttpUrl parsed=HttpUrl.parse(u);
		if(parsed==null || !parsed.isHttps() || parsed.host().isEmpty())
			return null;
		if(!parsed.encodedUsername().isEmpty() || !parsed.encodedPassword().isEmpty())
			return null;
		if(parsed.encodedQuery()!=null || parsed.fragment()!=null)
			return null;

		String canonical=parsed.toString();
		while(canonical.endsWith("/"))
			canonical=canonical.substring(0, canonical.length()-1);

		String lower=canonical.toLowerCase(Locale.ROOT);
		if(lower.endsWith("/chat/completions")){
			canonical=canonical.substring(0, canonical.length()-"/chat/completions".length());
		}else if(lower.endsWith("/models")){
			canonical=canonical.substring(0, canonical.length()-"/models".length());
		}

		HttpUrl base=HttpUrl.parse(canonical);
		if(base==null)
			return null;
		String path=base.encodedPath();
		if(path.isEmpty() || "/".equals(path)){
			return base.newBuilder().addPathSegment("v1").build().toString();
		}
		return canonical;
	}

	@Nullable
	public static String modelsEndpoint(@Nullable String url){
		String base=normalizeBaseUrl(url);
		return base==null ? null : base+"/models";
	}

	@Nullable
	public static String chatCompletionsEndpoint(@Nullable String url){
		String base=normalizeBaseUrl(url);
		return base==null ? null : base+"/chat/completions";
	}

	/**
	 * Mask an API key for display in settings subtitles without exposing the secret.
	 */
	public static String maskApiKey(@Nullable String apiKey){
		if(apiKey==null)
			return "";
		String trimmed=apiKey.trim();
		if(trimmed.isEmpty())
			return "";
		if(trimmed.length()<=8)
			return "••••••••";
		return "••••"+trimmed.substring(trimmed.length()-4);
	}

	/**
	 * Parse an OpenAI-compatible {@code /models} JSON payload and filter to models that support
	 * image input. When a provider supplies explicit modality/capability metadata (e.g. OpenRouter's
	 * {@code architecture.input_modalities} or {@code architecture.modality}), that metadata is
	 * trusted authoritatively. When a provider omits capability metadata (e.g. OpenAI's own
	 * {@code /v1/models}), a curated vision-model heuristic is applied.
	 */
	public static ModelsResult parseVisionModels(@Nullable String json){
		if(json==null || json.trim().isEmpty())
			throw new IllegalArgumentException("Empty models response");
		JsonElement root;
		try{
			root=JsonParser.parseString(json);
		}catch(Exception e){
			throw new IllegalArgumentException("Invalid JSON in models response", e);
		}
		JsonArray arr;
		if(root.isJsonObject() && root.getAsJsonObject().has("data") && root.getAsJsonObject().get("data").isJsonArray()){
			arr=root.getAsJsonObject().getAsJsonArray("data");
		}else if(root.isJsonArray()){
			arr=root.getAsJsonArray();
		}else{
			throw new IllegalArgumentException("Response does not contain a models list");
		}

		Set<String> allSet=new LinkedHashSet<>();
		Set<String> visionSet=new LinkedHashSet<>();
		for(JsonElement el:arr){
			if(!el.isJsonObject())
				continue;
			JsonObject obj=el.getAsJsonObject();
			if(!obj.has("id") || !obj.get("id").isJsonPrimitive())
				continue;
			String id=obj.get("id").getAsString().trim();
			if(id.isEmpty())
				continue;
			allSet.add(id);
			if(supportsImageInput(obj, id))
				visionSet.add(id);
		}
		List<String> all=new ArrayList<>(allSet);
		List<String> vision=new ArrayList<>(visionSet);
		Collections.sort(all, String.CASE_INSENSITIVE_ORDER);
		Collections.sort(vision, String.CASE_INSENSITIVE_ORDER);
		return new ModelsResult(vision, all, all.size());
	}

	static boolean supportsImageInput(JsonObject modelObj, String modelId){
		Boolean explicit=explicitImageInputCapability(modelObj);
		if(explicit!=null)
			return explicit;
		return heuristicSupportsImageInput(modelId);
	}

	@Nullable
	private static Boolean explicitImageInputCapability(JsonObject obj){
		// 1. OpenRouter / structured architecture metadata
		if(obj.has("architecture") && obj.get("architecture").isJsonObject()){
			JsonObject arch=obj.getAsJsonObject("architecture");
			Boolean fromInputModalities=arrayContainsModality(arch, "input_modalities", "image");
			if(fromInputModalities!=null)
				return fromInputModalities;
			if(arch.has("modality") && arch.get("modality").isJsonPrimitive()){
				String modality=arch.get("modality").getAsString().toLowerCase(Locale.ROOT);
				int arrow=modality.indexOf("->");
				String inputPart=arrow>=0 ? modality.substring(0, arrow) : modality;
				return inputPart.contains("image");
			}
		}
		// 2. Top-level input_modalities / modalities arrays
		Boolean topInput=arrayContainsModality(obj, "input_modalities", "image");
		if(topInput!=null)
			return topInput;
		Boolean topMod=arrayContainsModality(obj, "modalities", "image");
		if(topMod!=null)
			return topMod;

		// 3. Capabilities object or boolean flags
		if(obj.has("capabilities") && obj.get("capabilities").isJsonObject()){
			JsonObject caps=obj.getAsJsonObject("capabilities");
			if(caps.has("vision") && caps.get("vision").isJsonPrimitive())
				return caps.get("vision").getAsBoolean();
			if(caps.has("image_input") && caps.get("image_input").isJsonPrimitive())
				return caps.get("image_input").getAsBoolean();
		}
		if(obj.has("vision") && obj.get("vision").isJsonPrimitive())
			return obj.get("vision").getAsBoolean();
		if(obj.has("supports_vision") && obj.get("supports_vision").isJsonPrimitive())
			return obj.get("supports_vision").getAsBoolean();

		return null;
	}

	@Nullable
	private static Boolean arrayContainsModality(JsonObject obj, String field, String target){
		if(!obj.has(field) || !obj.get(field).isJsonArray())
			return null;
		JsonArray arr=obj.getAsJsonArray(field);
		for(JsonElement el:arr){
			if(el.isJsonPrimitive() && target.equalsIgnoreCase(el.getAsString().trim()))
				return Boolean.TRUE;
		}
		return Boolean.FALSE;
	}

	static boolean heuristicSupportsImageInput(@Nullable String modelId){
		if(modelId==null || modelId.isEmpty())
			return false;
		String lower=modelId.toLowerCase(Locale.ROOT);
		for(String excluded:NON_VISION_SUBSTRINGS){
			if(lower.contains(excluded))
				return false;
		}
		// Gemma 3 1B is text-only; 4B/12B/27B support image input
		if(lower.contains("gemma-3") && !lower.contains("gemma-3-1b") && !lower.contains("gemma-3n-e2b-text"))
			return true;
		// OpenAI o1/o3/o4 reasoning models (exact ID, dated variant, or slash-prefixed provider ID)
		if(matchesModelPrefix(lower, "o1") || matchesModelPrefix(lower, "o3") || matchesModelPrefix(lower, "o4"))
			return true;
		for(String pattern:KNOWN_VISION_PATTERNS){
			if(lower.contains(pattern))
				return true;
		}
		return false;
	}

	private static boolean matchesModelPrefix(String lowerModelId, String prefix){
		String name=lowerModelId;
		int slash=name.lastIndexOf('/');
		if(slash>=0)
			name=name.substring(slash+1);
		if(name.equals(prefix))
			return true;
		return name.startsWith(prefix+"-") || name.startsWith(prefix+".");
	}

	/**
	 * Resolve the system prompt sent to the vision model for the chosen style preset.
	 * Falls back to {@link #DEFAULT_SYSTEM_PROMPT} if {@code style} is null or a custom prompt is blank.
	 */
	public static String resolveSystemPrompt(
			@Nullable GlobalUserPreferences.AltTextPromptStyle style,
			@Nullable String customPrompt){
		if(style==null)
			return DEFAULT_SYSTEM_PROMPT;
		return switch(style){
			case CONCISE -> CONCISE_SYSTEM_PROMPT;
			case DETAILED -> DETAILED_SYSTEM_PROMPT;
			case CUSTOM -> {
				String trimmed=customPrompt==null ? "" : customPrompt.trim();
				yield trimmed.isEmpty() ? DEFAULT_SYSTEM_PROMPT : trimmed;
			}
			default -> DEFAULT_SYSTEM_PROMPT;
		};
	}

	/**
	 * Build an OpenAI Chat Completions vision request payload using the default system prompt.
	 */
	public static String buildChatCompletionsPayload(String model, String imageUrlOrDataUri, @Nullable String languageTag){
		return buildChatCompletionsPayload(model, imageUrlOrDataUri, languageTag, DEFAULT_SYSTEM_PROMPT);
	}

	/**
	 * Build an OpenAI Chat Completions vision request payload with an explicit system prompt.
	 */
	public static String buildChatCompletionsPayload(
			String model,
			String imageUrlOrDataUri,
			@Nullable String languageTag,
			@Nullable String systemPrompt){
		String effectiveSystemPrompt=(systemPrompt==null || systemPrompt.trim().isEmpty())
				? DEFAULT_SYSTEM_PROMPT
				: systemPrompt.trim();
		JsonObject root=new JsonObject();
		root.addProperty("model", model);

		JsonArray messages=new JsonArray();

		JsonObject systemMsg=new JsonObject();
		systemMsg.addProperty("role", "system");
		systemMsg.addProperty("content", effectiveSystemPrompt);
		messages.add(systemMsg);

		JsonObject userMsg=new JsonObject();
		userMsg.addProperty("role", "user");

		JsonArray content=new JsonArray();
		JsonObject textPart=new JsonObject();
		textPart.addProperty("type", "text");
		textPart.addProperty("text", buildUserPrompt(languageTag));
		content.add(textPart);

		JsonObject imagePart=new JsonObject();
		imagePart.addProperty("type", "image_url");
		JsonObject imageUrlObj=new JsonObject();
		imageUrlObj.addProperty("url", imageUrlOrDataUri);
		imagePart.add("image_url", imageUrlObj);
		content.add(imagePart);

		userMsg.add("content", content);
		messages.add(userMsg);

		root.add("messages", messages);
		return GSON.toJson(root);
	}

	static String buildUserPrompt(@Nullable String languageTag){
		if(languageTag!=null){
			String trimmed=languageTag.trim();
			if(!trimmed.isEmpty() && !"und".equalsIgnoreCase(trimmed)){
				Locale locale=Locale.forLanguageTag(trimmed);
				String displayLang=locale.getDisplayLanguage(Locale.ENGLISH);
				if(displayLang!=null && !displayLang.isEmpty() && !"und".equalsIgnoreCase(displayLang)){
					return "Write alt text for this image in "+displayLang+".";
				}
			}
		}
		return "Write alt text for this image.";
	}

	/**
	 * Extract and clean generated alt text from an OpenAI Chat Completions JSON response.
	 */
	public static String parseGeneratedAltText(@Nullable String json){
		if(json==null || json.trim().isEmpty())
			throw new IllegalArgumentException("Empty response from model");
		JsonObject root;
		try{
			root=JsonParser.parseString(json).getAsJsonObject();
		}catch(Exception e){
			throw new IllegalArgumentException("Invalid JSON response from model", e);
		}
		if(!root.has("choices") || !root.get("choices").isJsonArray())
			throw new IllegalArgumentException("Model response contains no choices");
		JsonArray choices=root.getAsJsonArray("choices");
		if(choices.isEmpty() || !choices.get(0).isJsonObject())
			throw new IllegalArgumentException("Model returned an empty choices list");
		JsonObject choice=choices.get(0).getAsJsonObject();
		if(!choice.has("message") || !choice.get("message").isJsonObject())
			throw new IllegalArgumentException("Model response has no message");
		JsonObject message=choice.getAsJsonObject("message");
		if(!message.has("content") || message.get("content").isJsonNull())
			throw new IllegalArgumentException("Model returned empty alt text");

		JsonElement contentEl=message.get("content");
		String text;
		if(contentEl.isJsonPrimitive()){
			text=contentEl.getAsString();
		}else if(contentEl.isJsonArray()){
			StringBuilder sb=new StringBuilder();
			for(JsonElement part:contentEl.getAsJsonArray()){
				if(part.isJsonObject()){
					JsonObject p=part.getAsJsonObject();
					if(p.has("text") && p.get("text").isJsonPrimitive()){
						if(sb.length()>0)
							sb.append('\n');
						sb.append(p.get("text").getAsString());
					}
				}else if(part.isJsonPrimitive()){
					if(sb.length()>0)
						sb.append('\n');
					sb.append(part.getAsString());
				}
			}
			text=sb.toString();
		}else{
			throw new IllegalArgumentException("Unsupported response content format");
		}

		text=cleanAltText(text);
		if(text.isEmpty())
			throw new IllegalArgumentException("Model returned blank alt text");
		return text;
	}

	static String cleanAltText(String raw){
		String s=raw==null ? "" : raw.trim();
		if(s.length()>=2 && s.startsWith("\"") && s.endsWith("\"")){
			String inner=s.substring(1, s.length()-1).trim();
			if(!inner.isEmpty() && !inner.contains("\""))
				s=inner;
		}
		if(s.length()>ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH){
			s=s.substring(0, ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH).trim();
		}
		return s;
	}

	/**
	 * Extract a concise, user-facing error message from an OpenAI-compatible HTTP error response.
	 */
	public static String extractErrorMessage(int httpCode, @Nullable String responseBody){
		String detail=parseErrorDetail(responseBody);
		if(detail!=null && !detail.isEmpty()){
			if(detail.length()>MAX_ERROR_MESSAGE_LENGTH)
				detail=detail.substring(0, MAX_ERROR_MESSAGE_LENGTH-1)+"…";
			return detail+" (HTTP "+httpCode+")";
		}
		if(httpCode==401 || httpCode==403)
			return "Authentication failed (HTTP "+httpCode+"). Check your API key.";
		if(httpCode==404)
			return "Endpoint or model not found (HTTP 404). Check your API URL and selected model.";
		if(httpCode==429)
			return "Rate limit exceeded (HTTP 429). Please try again shortly.";
		if(httpCode>=500)
			return "Server error (HTTP "+httpCode+"). Please try again later.";
		return "Request failed (HTTP "+httpCode+").";
	}

	@Nullable
	private static String parseErrorDetail(@Nullable String body){
		if(body==null || body.trim().isEmpty())
			return null;
		try{
			JsonElement root=JsonParser.parseString(body);
			if(!root.isJsonObject())
				return null;
			JsonObject obj=root.getAsJsonObject();
			if(obj.has("error")){
				JsonElement err=obj.get("error");
				if(err.isJsonObject()){
					JsonObject errObj=err.getAsJsonObject();
					if(errObj.has("message") && errObj.get("message").isJsonPrimitive())
						return errObj.get("message").getAsString().trim();
				}else if(err.isJsonPrimitive()){
					return err.getAsString().trim();
				}
			}
			if(obj.has("message") && obj.get("message").isJsonPrimitive())
				return obj.get("message").getAsString().trim();
			if(obj.has("detail") && obj.get("detail").isJsonPrimitive())
				return obj.get("detail").getAsString().trim();
		}catch(Exception ignored){
		}
		return null;
	}

	static String readCapped(InputStream in, int maxBytes) throws IOException{
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] buf=new byte[8192];
		int total=0;
		int read;
		while((read=in.read(buf))!=-1){
			total+=read;
			if(total>maxBytes)
				throw new IOException("Response exceeds "+maxBytes+" bytes");
			out.write(buf, 0, read);
		}
		return out.toString(StandardCharsets.UTF_8.name());
	}

	private static OkHttpClient clientWithTimeout(){
		return MastodonAPIController.getHttpClient().newBuilder()
				.readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
				.build();
	}

	/**
	 * Test credentials and fetch available vision-capable models from {@code GET <base>/models}.
	 */
	public static Handle fetchVisionModels(String apiUrl, @Nullable String apiKey, Callback<ModelsResult> callback){
		Handle handle=new Handle();
		String endpoint=modelsEndpoint(apiUrl);
		if(endpoint==null){
			deliverError(handle, callback, new MastodonErrorResponse("Enter a valid https:// API URL.", 0, null));
			return handle;
		}
		Request.Builder rb=new Request.Builder()
				.url(endpoint)
				.get()
				.header("Accept", "application/json");
		if(apiKey!=null && !apiKey.trim().isEmpty())
			rb.header("Authorization", "Bearer "+apiKey.trim());

		Call call=clientWithTimeout().newCall(rb.build());
		if(!handle.attach(call))
			return handle;

		call.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(@NonNull Call call, @NonNull IOException e){
				if(handle.isCanceled() || call.isCanceled())
					return;
				if(BuildConfig.DEBUG)
					Log.w(TAG, "fetchVisionModels network error", e);
				deliverError(handle, callback, new MastodonErrorResponse(networkErrorMessage(e), 0, e));
			}

			@Override
			public void onResponse(@NonNull Call call, @NonNull Response response){
				try(response){
					if(handle.isCanceled())
						return;
					String body=response.body()!=null
							? readCapped(response.body().byteStream(), MAX_MODELS_RESPONSE_BYTES)
							: "";
					if(!response.isSuccessful()){
						String msg=extractErrorMessage(response.code(), body);
						deliverError(handle, callback, new MastodonErrorResponse(msg, response.code(), null));
						return;
					}
					ModelsResult result=parseVisionModels(body);
					deliverSuccess(handle, callback, result);
				}catch(Exception e){
					if(handle.isCanceled())
						return;
					if(BuildConfig.DEBUG)
						Log.w(TAG, "fetchVisionModels parse error", e);
					String msg=e.getMessage()!=null && !e.getMessage().isEmpty()
							? e.getMessage()
							: "Failed to parse models list.";
					deliverError(handle, callback, new MastodonErrorResponse(msg, response.code(), e));
				}
			}
		});
		return handle;
	}

	/**
	 * Encode an image attachment and request alt text from {@code POST <base>/chat/completions}.
	 */
	public static Handle generateAltText(
			Context appContext,
			String apiUrl,
			@Nullable String apiKey,
			String model,
			@Nullable Uri localUri,
			@Nullable File localFile,
			@Nullable String remoteImageUrl,
			@Nullable String languageTag,
			@Nullable String systemPrompt,
			Callback<String> callback){
		Handle handle=new Handle();
		String endpoint=chatCompletionsEndpoint(apiUrl);
		String trimmedModel=model==null ? "" : model.trim();
		if(endpoint==null || trimmedModel.isEmpty()){
			deliverError(handle, callback, new MastodonErrorResponse("AI alt text is not configured. Check Settings → Media & captions.", 0, null));
			return handle;
		}
		Context ctx=appContext.getApplicationContext();

		MastodonAPIController.runInBackground(()->{
			if(handle.isCanceled())
				return;
			String imageUrlOrDataUri;
			try{
				if(localFile!=null && localFile.isFile()){
					imageUrlOrDataUri=encodeFileAsDataUri(localFile);
				}else if(localUri!=null){
					imageUrlOrDataUri=encodeUriAsDataUri(ctx, localUri);
				}else if(remoteImageUrl!=null && remoteImageUrl.regionMatches(true, 0, "https://", 0, 8)){
					imageUrlOrDataUri=remoteImageUrl;
				}else{
					throw new IOException("Could not read image data.");
				}
			}catch(Exception e){
				if(handle.isCanceled())
					return;
				if(BuildConfig.DEBUG)
					Log.w(TAG, "generateAltText image preparation failed", e);
				String msg=e.getMessage()!=null && !e.getMessage().isEmpty()
						? "Could not prepare image: "+e.getMessage()
						: "Could not read image for alt text generation.";
				deliverError(handle, callback, new MastodonErrorResponse(msg, 0, e));
				return;
			}

			if(handle.isCanceled())
				return;

			String payload=buildChatCompletionsPayload(trimmedModel, imageUrlOrDataUri, languageTag, systemPrompt);
			Request.Builder rb=new Request.Builder()
					.url(endpoint)
					.post(RequestBody.create(payload, JSON))
					.header("Accept", "application/json");
			if(apiKey!=null && !apiKey.trim().isEmpty())
				rb.header("Authorization", "Bearer "+apiKey.trim());

			Call call=clientWithTimeout().newCall(rb.build());
			if(!handle.attach(call))
				return;

			call.enqueue(new okhttp3.Callback(){
				@Override
				public void onFailure(@NonNull Call call, @NonNull IOException e){
					if(handle.isCanceled() || call.isCanceled())
						return;
					if(BuildConfig.DEBUG)
						Log.w(TAG, "generateAltText network error", e);
					deliverError(handle, callback, new MastodonErrorResponse(networkErrorMessage(e), 0, e));
				}

				@Override
				public void onResponse(@NonNull Call call, @NonNull Response response){
					try(response){
						if(handle.isCanceled())
							return;
						String body=response.body()!=null
								? readCapped(response.body().byteStream(), MAX_CHAT_RESPONSE_BYTES)
								: "";
						if(!response.isSuccessful()){
							String msg=extractErrorMessage(response.code(), body);
							deliverError(handle, callback, new MastodonErrorResponse(msg, response.code(), null));
							return;
						}
						String altText=parseGeneratedAltText(body);
						deliverSuccess(handle, callback, altText);
					}catch(Exception e){
						if(handle.isCanceled())
							return;
						if(BuildConfig.DEBUG)
							Log.w(TAG, "generateAltText parse error", e);
						String msg=e.getMessage()!=null && !e.getMessage().isEmpty()
								? e.getMessage()
								: "Failed to parse generated alt text.";
						deliverError(handle, callback, new MastodonErrorResponse(msg, response.code(), e));
					}
				}
			});
		});

		return handle;
	}

	private static String networkErrorMessage(IOException e){
		String msg=e.getMessage();
		if(msg==null || msg.trim().isEmpty())
			return "Network error. Check your connection and API URL.";
		return "Network error: "+msg.trim();
	}

	private static String encodeFileAsDataUri(File file) throws IOException{
		BitmapFactory.Options bounds=new BitmapFactory.Options();
		bounds.inJustDecodeBounds=true;
		try(InputStream in=new FileInputStream(file)){
			BitmapFactory.decodeStream(in, null, bounds);
		}
		int orientation=ExifInterface.ORIENTATION_NORMAL;
		try{
			orientation=new ExifInterface(file.getAbsolutePath())
					.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
		}catch(Exception ignored){
		}
		BitmapFactory.Options opts=new BitmapFactory.Options();
		opts.inSampleSize=computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_DIMENSION);
		Bitmap decoded;
		try(InputStream in=new FileInputStream(file)){
			decoded=BitmapFactory.decodeStream(in, null, opts);
		}
		return encodeBitmapAsJpegDataUri(decoded, orientation);
	}

	private static String encodeUriAsDataUri(Context ctx, Uri uri) throws IOException{
		BitmapFactory.Options bounds=new BitmapFactory.Options();
		bounds.inJustDecodeBounds=true;
		try(InputStream in=ctx.getContentResolver().openInputStream(uri)){
			if(in==null)
				throw new IOException("Unable to open image");
			BitmapFactory.decodeStream(in, null, bounds);
		}
		int orientation=ExifInterface.ORIENTATION_NORMAL;
		try(InputStream in=ctx.getContentResolver().openInputStream(uri)){
			if(in!=null)
				orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
		}catch(Exception ignored){
		}
		BitmapFactory.Options opts=new BitmapFactory.Options();
		opts.inSampleSize=computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_DIMENSION);
		Bitmap decoded;
		try(InputStream in=ctx.getContentResolver().openInputStream(uri)){
			if(in==null)
				throw new IOException("Unable to open image");
			decoded=BitmapFactory.decodeStream(in, null, opts);
		}
		return encodeBitmapAsJpegDataUri(decoded, orientation);
	}

	static int computeInSampleSize(int width, int height, int maxDim){
		if(width<=0 || height<=0 || maxDim<=0)
			return 1;
		int inSampleSize=1;
		int max=Math.max(width, height);
		while(max/(inSampleSize*2)>=maxDim){
			inSampleSize*=2;
		}
		return inSampleSize;
	}

	private static String encodeBitmapAsJpegDataUri(@Nullable Bitmap decoded, int exifOrientation) throws IOException{
		if(decoded==null)
			throw new IOException("Unsupported or unreadable image format");
		Bitmap current=decoded;
		try{
			Matrix matrix=matrixForExifOrientation(exifOrientation);
			if(matrix!=null){
				Bitmap rotated=Bitmap.createBitmap(current, 0, 0, current.getWidth(), current.getHeight(), matrix, true);
				if(rotated!=current){
					current.recycle();
					current=rotated;
				}
			}
			int longest=Math.max(current.getWidth(), current.getHeight());
			if(longest>MAX_IMAGE_DIMENSION){
				float scale=MAX_IMAGE_DIMENSION/(float)longest;
				int w=Math.max(1, Math.round(current.getWidth()*scale));
				int h=Math.max(1, Math.round(current.getHeight()*scale));
				Bitmap scaled=Bitmap.createScaledBitmap(current, w, h, true);
				if(scaled!=current){
					current.recycle();
					current=scaled;
				}
			}
			ByteArrayOutputStream baos=new ByteArrayOutputStream();
			if(!current.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos))
				throw new IOException("Failed to encode image as JPEG");
			String b64=Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
			return "data:image/jpeg;base64,"+b64;
		}finally{
			if(current!=null && !current.isRecycled())
				current.recycle();
		}
	}

	@Nullable
	private static Matrix matrixForExifOrientation(int orientation){
		Matrix m=new Matrix();
		switch(orientation){
			case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1, 1);
			case ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180);
			case ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
				m.setRotate(180);
				m.postScale(-1, 1);
			}
			case ExifInterface.ORIENTATION_TRANSPOSE -> {
				m.setRotate(90);
				m.postScale(-1, 1);
			}
			case ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90);
			case ExifInterface.ORIENTATION_TRANSVERSE -> {
				m.setRotate(-90);
				m.postScale(-1, 1);
			}
			case ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90);
			default -> {
				return null;
			}
		}
		return m;
	}

	private static <T> void deliverSuccess(Handle handle, Callback<T> callback, T result){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onSuccess(result);
		});
	}

	private static <T> void deliverError(Handle handle, Callback<T> callback, MastodonErrorResponse err){
		UiUtils.runOnUiThread(()->{
			if(!handle.isCanceled())
				callback.onError(err);
		});
	}
}
