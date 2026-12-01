package org.joinmastodon.android.api;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.model.Translation;
import org.joinmastodon.android.ui.utils.UiUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

import androidx.annotation.Nullable;
import me.grishka.appkit.api.Callback;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * MAMMUT: universal translation fallback. When the user's instance has no built-in
 * translator (or its translate endpoint fails), Mammut can translate through a
 * user-configured LibreTranslate endpoint instead. LibreTranslate is open-source and
 * self-hostable, so the app stays fully open-source and the user controls where the
 * text goes. The instance's own translator is still preferred when it works.
 *
 * The request-building, response-parsing and endpoint-normalization logic is pure and
 * unit-tested; only {@link #translate} touches the network, and it reports back on the
 * main thread through the appkit {@link Callback} contract.
 */
public class LibreTranslateClient{
	private static final Gson GSON=new Gson();
	private static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
	static final int MAX_RESPONSE_BYTES=512*1024;
	private static final int MAX_DETECT_CHARS=2000;
	private static final Pattern BARE_URL_PATTERN=Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
	private static final Pattern HANDLE_PATTERN=Pattern.compile("(?<!\\S)@[\\w.-]+(?:@[\\w.-]+)?");

	/** Cancellable handle covering both the optional {@code /detect} step and {@code /translate}. */
	public static final class TranslationHandle{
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

	private LibreTranslateClient(){}

	/** True when a usable fallback endpoint is configured. */
	public static boolean isConfigured(String url){
		return normalizeEndpoint(url)!=null;
	}

	/** The built-in Mammut Translate endpoint, available to every user out of the box. */
	public static final String MAMMUT_TRANSLATE_URL="https://translate.snakepit.us";

	/**
	 * Resolve the fallback endpoint for the selected translation service. MAMMUT uses the
	 * built-in endpoint; CUSTOM uses the user's normalized URL (null if invalid); OFF disables
	 * the fallback entirely (null). Pure so the routing decision is unit-testable.
	 */
	public static String effectiveUrl(GlobalUserPreferences.TranslationService service, String customUrl){
		switch(service){
			case MAMMUT: return MAMMUT_TRANSLATE_URL;
			case CUSTOM: return normalizeEndpoint(customUrl);
			default: return null;
		}
	}

	/** The API key only applies to a custom instance; Mammut Translate needs none. */
	public static String effectiveApiKey(GlobalUserPreferences.TranslationService service, String customKey){
		return service==GlobalUserPreferences.TranslationService.CUSTOM ? customKey : null;
	}

	/** True when the selected service yields a usable fallback endpoint. */
	public static boolean isFallbackEnabled(GlobalUserPreferences.TranslationService service, String customUrl){
		return effectiveUrl(service, customUrl)!=null;
	}

	/**
	 * Smart-hybrid translation routing plan:
	 * <ul>
	 *   <li>{@link #SERVER_THEN_LIBRETRANSLATE}: post is explicitly tagged with a different language and a client translator is enabled — try the instance's translator (e.g. DeepL) first, falling back to LibreTranslate on error.</li>
	 *   <li>{@link #SERVER_ONLY}: post is tagged with a different language and client translation is off — use instance translation only.</li>
	 *   <li>{@link #LIBRETRANSLATE_ONLY}: post is untagged or tagged with the user's own language while a client translator is enabled — skip the instance endpoint and translate directly via LibreTranslate with {@code source="auto"}.</li>
	 *   <li>{@link #NONE}: post cannot be translated (empty, non-public/unlisted, or untagged/same-language with client translation off).</li>
	 * </ul>
	 */
	public enum Route{
		SERVER_THEN_LIBRETRANSLATE,
		SERVER_ONLY,
		LIBRETRANSLATE_ONLY,
		NONE
	}

	private static String primarySubtag(@Nullable String lang){
		if(lang==null)
			return "";
		String s=lang.trim().toLowerCase(Locale.ROOT);
		if(s.isEmpty())
			return "";
		int dash=s.indexOf('-');
		int under=s.indexOf('_');
		int cut=dash>=0 && under>=0 ? Math.min(dash, under) : Math.max(dash, under);
		return cut>=0 ? s.substring(0, cut) : s;
	}

	/**
	 * True when {@code postLanguage} is an explicit language tag (not empty, {@code und}, or
	 * {@code auto}) whose primary subtag differs from {@code targetLanguage}.
	 */
	public static boolean isDifferentLanguage(@Nullable String postLanguage, @Nullable String targetLanguage){
		String post=primarySubtag(postLanguage);
		if(post.isEmpty() || "und".equals(post) || "auto".equals(post))
			return false;
		String target=primarySubtag(targetLanguage);
		return !post.equals(target);
	}

	/**
	 * Resolves the {@code source} language sent to LibreTranslate: uses the post's language tag
	 * only when it explicitly differs from {@code targetLanguage}, otherwise {@code "auto"} so
	 * LibreTranslate auto-detects untagged or mistagged posts instead of performing a same-language no-op.
	 */
	public static String resolveSourceLanguage(@Nullable String postLanguage, @Nullable String targetLanguage){
		if(isDifferentLanguage(postLanguage, targetLanguage))
			return postLanguage.trim();
		return "auto";
	}

	/** Pure smart-hybrid route selection for a post. */
	public static Route chooseRoute(boolean hasContent, boolean isPublicOrUnlisted,
			@Nullable String postLanguage, @Nullable String targetLanguage, boolean hasClientTranslator){
		if(!hasContent || !isPublicOrUnlisted)
			return Route.NONE;
		if(isDifferentLanguage(postLanguage, targetLanguage))
			return hasClientTranslator ? Route.SERVER_THEN_LIBRETRANSLATE : Route.SERVER_ONLY;
		return hasClientTranslator ? Route.LIBRETRANSLATE_ONLY : Route.NONE;
	}

	/**
	 * Normalize a user-entered URL into a LibreTranslate {@code /translate} endpoint.
	 * Accepts either the service base URL or a full {@code /translate} URL. Strictly requires
	 * HTTPS and a valid {@link HttpUrl} with no embedded credentials, query, or fragment so
	 * malformed or cleartext entries never hit the network or crash {@link Request.Builder}.
	 */
	public static String normalizeEndpoint(String url){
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
		if(parsed.encodedPath().endsWith("/translate"))
			return parsed.toString();
		return parsed.newBuilder().addPathSegment("translate").build().toString();
	}

	/**
	 * Normalize a user-entered URL into the sibling LibreTranslate {@code /detect} endpoint
	 * corresponding to {@link #normalizeEndpoint(String)}.
	 */
	@Nullable
	public static String normalizeDetectEndpoint(String url){
		String translate=normalizeEndpoint(url);
		if(translate==null || !translate.endsWith("/translate"))
			return null;
		return translate.substring(0, translate.length()-"translate".length())+"detect";
	}

	/**
	 * Extracts clean human prose from Mastodon HTML for language detection.
	 * Sending raw HTML (with {@code <a href=... translate="no">}, {@code <span class="invisible">},
	 * URLs, and {@code @handles}) to LibreTranslate's auto-detector frequently misidentifies
	 * languages (e.g. Spanish as Catalan) and leaves the post untranslated.
	 */
	public static String extractProseForDetection(@Nullable String html){
		if(html==null || html.isEmpty())
			return "";
		Document doc=Jsoup.parseBodyFragment(html);
		doc.select("[translate=no], a, .invisible").remove();
		String prose=cleanForDetection(doc.body().text());
		if(prose.isEmpty()){
			prose=cleanForDetection(Jsoup.parseBodyFragment(html).text());
		}
		if(prose.length()>MAX_DETECT_CHARS)
			prose=prose.substring(0, MAX_DETECT_CHARS).trim();
		return prose;
	}

	private static String cleanForDetection(String text){
		if(text==null || text.isEmpty())
			return "";
		String s=BARE_URL_PATTERN.matcher(text).replaceAll(" ");
		s=HANDLE_PATTERN.matcher(s).replaceAll(" ");
		return s.replaceAll("\\s+", " ").trim();
	}

	/** Build the LibreTranslate {@code /detect} request body. */
	public static String buildDetectPayload(String text, @Nullable String apiKey){
		JsonObject o=new JsonObject();
		o.addProperty("q", text==null ? "" : text);
		if(apiKey!=null && !apiKey.isEmpty())
			o.addProperty("api_key", apiKey);
		return GSON.toJson(o);
	}

	/**
	 * Picks the highest-confidence detected language from a LibreTranslate {@code /detect} JSON
	 * array whose primary subtag differs from {@code targetLanguage}. Skipping same-as-target
	 * candidates handles mixed-language posts (e.g. foreign prose + English footer) when the user
	 * explicitly requested translation. Returns {@code null} when no usable candidate exists.
	 */
	@Nullable
	public static String pickDetectedLanguage(@Nullable String detectJson, @Nullable String targetLanguage){
		if(detectJson==null || detectJson.isEmpty())
			return null;
		JsonElement root;
		try{
			root=JsonParser.parseString(detectJson);
		}catch(Exception e){
			return null;
		}
		if(!root.isJsonArray())
			return null;
		JsonArray arr=root.getAsJsonArray();
		String bestLang=null;
		double bestConfidence=-1;
		for(JsonElement el:arr){
			if(!el.isJsonObject())
				continue;
			JsonObject obj=el.getAsJsonObject();
			if(!obj.has("language") || obj.get("language").isJsonNull())
				continue;
			String lang=obj.get("language").getAsString().trim();
			if(!isDifferentLanguage(lang, targetLanguage))
				continue;
			double confidence=obj.has("confidence") && !obj.get("confidence").isJsonNull()
					? obj.get("confidence").getAsDouble() : 1.0;
			if(confidence<=0)
				continue;
			if(confidence>bestConfidence){
				bestConfidence=confidence;
				bestLang=lang;
			}
		}
		return bestLang;
	}

	static String readCapped(InputStream in, int maxBytes) throws IOException{
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] buf=new byte[4096];
		int total=0;
		int read;
		while((read=in.read(buf))!=-1){
			total+=read;
			if(total>maxBytes)
				throw new IOException("LibreTranslate response exceeds "+maxBytes+" bytes");
			out.write(buf, 0, read);
		}
		return out.toString(StandardCharsets.UTF_8.name());
	}

	/** Build the LibreTranslate request body. HTML format preserves post markup. */
	public static String buildPayload(String content, String sourceLang, String targetLang, String apiKey){
		JsonObject o=new JsonObject();
		o.addProperty("q", content==null ? "" : content);
		o.addProperty("source", resolveSourceLanguage(sourceLang, targetLang));
		o.addProperty("target", targetLang==null ? "" : targetLang);
		o.addProperty("format", "html");
		if(apiKey!=null && !apiKey.isEmpty())
			o.addProperty("api_key", apiKey);
		return GSON.toJson(o);
	}

	/**
	 * Parse a LibreTranslate response into the app's {@link Translation} model.
	 * {@code detectedSourceLanguage} is always non-null (the display footer runs it through
	 * {@code Locale.forLanguageTag}); when the service omits it we fall back to the language
	 * we asked to translate from, then to {@code und}.
	 */
	public static Translation parseTranslation(String json, String fallbackSourceLang){
		JsonObject o=JsonParser.parseString(json).getAsJsonObject();
		if(!o.has("translatedText") || o.get("translatedText").isJsonNull())
			throw new IllegalArgumentException("LibreTranslate response has no translatedText");
		Translation t=new Translation();
		t.content=o.get("translatedText").getAsString();
		t.provider="LibreTranslate";
		String detected=null;
		if(o.has("detectedLanguage") && o.get("detectedLanguage").isJsonObject()){
			JsonObject d=o.getAsJsonObject("detectedLanguage");
			if(d.has("language") && !d.get("language").isJsonNull())
				detected=d.get("language").getAsString();
		}
		if(detected==null || detected.isEmpty() || "auto".equalsIgnoreCase(detected))
			detected=fallbackSourceLang;
		if(detected==null || detected.isEmpty() || "auto".equalsIgnoreCase(detected))
			detected="und";
		t.detectedSourceLanguage=detected;
		return t;
	}

	/**
	 * Translate {@code content} (HTML) through the configured endpoint. Success and error
	 * callbacks both run on the main thread. When the source language must be auto-detected,
	 * runs {@code /detect} on clean prose stripped of HTML tags, URLs, and mentions first so
	 * markup does not confuse the language detector, falling back to {@code source="auto"} if
	 * {@code /detect} is unavailable. Returns a {@link TranslationHandle} so callers can cancel.
	 */
	@Nullable
	public static TranslationHandle translate(String endpointUrl, String apiKey, String content, String sourceLang, String targetLang, Callback<Translation> callback){
		String endpoint=normalizeEndpoint(endpointUrl);
		if(endpoint==null){
			UiUtils.runOnUiThread(()->callback.onError(new MastodonErrorResponse("No LibreTranslate endpoint configured", -1, null)));
			return null;
		}
		TranslationHandle handle=new TranslationHandle();
		String effectiveSource=resolveSourceLanguage(sourceLang, targetLang);
		if("auto".equals(effectiveSource)){
			String detectEndpoint=normalizeDetectEndpoint(endpoint);
			String prose=extractProseForDetection(content);
			if(detectEndpoint!=null && !prose.isEmpty()){
				Request detectReq;
				try{
					detectReq=new Request.Builder()
							.url(detectEndpoint)
							.post(RequestBody.create(JSON, buildDetectPayload(prose, apiKey)))
							.build();
				}catch(IllegalArgumentException e){
					enqueueTranslate(handle, endpoint, apiKey, content, "auto", targetLang, callback);
					return handle;
				}
				Call detectCall=MastodonAPIController.getHttpClient().newCall(detectReq);
				if(!handle.attach(detectCall))
					return handle;
				detectCall.enqueue(new okhttp3.Callback(){
					@Override
					public void onFailure(Call call, IOException e){
						if(handle.isCanceled() || call.isCanceled())
							return;
						enqueueTranslate(handle, endpoint, apiKey, content, "auto", targetLang, callback);
					}

					@Override
					public void onResponse(Call call, Response response){
						String detected=null;
						try{
							if(handle.isCanceled() || call.isCanceled())
								return;
							if(response.isSuccessful() && response.body()!=null){
								String body=readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES);
								detected=pickDetectedLanguage(body, targetLang);
							}
						}catch(Exception ignored){
							// Fall back to /translate with source="auto"
						}finally{
							response.close();
						}
						if(handle.isCanceled() || call.isCanceled())
							return;
						enqueueTranslate(handle, endpoint, apiKey, content, detected!=null ? detected : "auto", targetLang, callback);
					}
				});
				return handle;
			}
		}
		enqueueTranslate(handle, endpoint, apiKey, content, effectiveSource, targetLang, callback);
		return handle;
	}

	private static void enqueueTranslate(TranslationHandle handle, String endpoint, String apiKey,
			String content, String sourceLang, String targetLang, Callback<Translation> callback){
		if(handle.isCanceled())
			return;
		String effectiveSource=resolveSourceLanguage(sourceLang, targetLang);
		String fallbackSource="auto".equals(effectiveSource) ? null : effectiveSource;
		Request req;
		try{
			req=new Request.Builder()
					.url(endpoint)
					.post(RequestBody.create(JSON, buildPayload(content, effectiveSource, targetLang, apiKey)))
					.build();
		}catch(IllegalArgumentException e){
			UiUtils.runOnUiThread(()->{
				if(!handle.isCanceled())
					callback.onError(new MastodonErrorResponse("Invalid LibreTranslate endpoint", -1, e));
			});
			return;
		}
		OkHttpClient client=MastodonAPIController.getHttpClient();
		Call call=client.newCall(req);
		if(!handle.attach(call))
			return;
		call.enqueue(new okhttp3.Callback(){
			@Override
			public void onFailure(Call call, IOException e){
				if(handle.isCanceled() || call.isCanceled())
					return;
				UiUtils.runOnUiThread(()->{
					if(!handle.isCanceled())
						callback.onError(new MastodonErrorResponse("LibreTranslate request failed", -1, e));
				});
			}

			@Override
			public void onResponse(Call call, Response response){
				try{
					if(handle.isCanceled() || call.isCanceled())
						return;
					if(!response.isSuccessful()){
						UiUtils.runOnUiThread(()->{
							if(!handle.isCanceled())
								callback.onError(new MastodonErrorResponse("LibreTranslate HTTP "+response.code(), response.code(), null));
						});
						return;
					}
					String body=response.body()!=null ? readCapped(response.body().byteStream(), MAX_RESPONSE_BYTES) : "";
					Translation t=parseTranslation(body, fallbackSource);
					UiUtils.runOnUiThread(()->{
						if(!handle.isCanceled() && !call.isCanceled())
							callback.onSuccess(t);
					});
				}catch(Exception e){
					if(!handle.isCanceled() && !call.isCanceled())
						UiUtils.runOnUiThread(()->{
							if(!handle.isCanceled())
								callback.onError(new MastodonErrorResponse("LibreTranslate response unreadable", -1, e));
						});
				}finally{
					response.close();
				}
			}
		});
	}
}