package org.joinmastodon.android.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.joinmastodon.android.GlobalUserPreferences;
import org.joinmastodon.android.ui.utils.ImageDescriptionMetadata;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for Mammut's OpenAI-compatible AI alt text generation client.
 */
public class AltTextGeneratorClientTest{

	// --- URL normalization & configuration ---

	@Test
	public void rejectsInvalidAndNonHttpsUrls(){
		assertNull(AltTextGeneratorClient.normalizeBaseUrl(null));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl(""));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("   "));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("http://api.openai.com/v1"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("http://localhost:11434/v1"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("api.openai.com/v1"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("https://"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("https://user:pass@api.openai.com/v1"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/v1?foo=bar"));
		assertNull(AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/v1#frag"));
	}

	@Test
	public void normalizesCommonOpenAiCompatibleUrlShapes(){
		assertEquals("https://api.openai.com/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com"));
		assertEquals("https://api.openai.com/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/"));
		assertEquals("https://api.openai.com/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/v1/"));
		assertEquals("https://api.openai.com/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/v1/chat/completions"));
		assertEquals("https://api.openai.com/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://api.openai.com/v1/models"));
		assertEquals("https://openrouter.ai/api/v1",
				AltTextGeneratorClient.normalizeBaseUrl("https://openrouter.ai/api/v1/"));
		assertEquals("https://generativelanguage.googleapis.com/v1beta/openai",
				AltTextGeneratorClient.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"));
	}

	@Test
	public void derivesModelsAndChatCompletionsEndpoints(){
		assertEquals("https://openrouter.ai/api/v1/models",
				AltTextGeneratorClient.modelsEndpoint("https://openrouter.ai/api/v1"));
		assertEquals("https://openrouter.ai/api/v1/chat/completions",
				AltTextGeneratorClient.chatCompletionsEndpoint("https://openrouter.ai/api/v1"));
		assertEquals("https://api.openai.com/v1/models",
				AltTextGeneratorClient.modelsEndpoint("https://api.openai.com"));
		assertEquals("https://api.openai.com/v1/chat/completions",
				AltTextGeneratorClient.chatCompletionsEndpoint("https://api.openai.com"));
	}

	@Test
	public void isConfiguredRequiresValidUrlAndModel(){
		assertFalse(AltTextGeneratorClient.isConfigured("", "sk-123", "gpt-4o-mini"));
		assertFalse(AltTextGeneratorClient.isConfigured("https://api.openai.com/v1", "sk-123", ""));
		assertFalse(AltTextGeneratorClient.isConfigured("http://api.openai.com/v1", "sk-123", "gpt-4o-mini"));
		assertTrue(AltTextGeneratorClient.isConfigured("https://api.openai.com/v1", "sk-123", "gpt-4o-mini"));
		// Keyless self-hosted HTTPS proxies are allowed
		assertTrue(AltTextGeneratorClient.isConfigured("https://ollama.example.com/v1", "", "llava"));
	}

	@Test
	public void maskApiKeyHidesSecrets(){
		assertEquals("", AltTextGeneratorClient.maskApiKey(null));
		assertEquals("", AltTextGeneratorClient.maskApiKey("   "));
		assertEquals("••••••••", AltTextGeneratorClient.maskApiKey("short"));
		assertEquals("••••••••", AltTextGeneratorClient.maskApiKey("12345678"));
		assertEquals("••••wxyz", AltTextGeneratorClient.maskApiKey("sk-proj-123456wxyz"));
	}

	// --- Vision model filtering ---

	@Test
	public void openRouterMetadataIsTrustedAuthoritatively(){
		String json="{\"data\":["
				+"{\"id\":\"anthropic/claude-3.7-sonnet\",\"architecture\":{\"input_modalities\":[\"text\",\"image\"],\"modality\":\"text+image->text\"}},"
				+"{\"id\":\"meta-llama/llama-3.3-70b-instruct\",\"architecture\":{\"input_modalities\":[\"text\"],\"modality\":\"text->text\"}},"
				+"{\"id\":\"custom/unusual-vlm\",\"architecture\":{\"modality\":\"text+image->text\"}},"
				+"{\"id\":\"custom/image-gen-only\",\"architecture\":{\"modality\":\"text->image\"}},"
				+"{\"id\":\"openai/gpt-4o\",\"architecture\":{\"input_modalities\":[\"text\"]}}"
				+"]}";
		AltTextGeneratorClient.ModelsResult res=AltTextGeneratorClient.parseVisionModels(json);
		assertEquals(5, res.totalCount);
		// Explicit input_modalities=["text"] overrides name heuristic; text->image is output-only, not image input
		assertEquals(Arrays.asList("anthropic/claude-3.7-sonnet", "custom/unusual-vlm"), res.visionModels);
	}

	@Test
	public void capabilitiesAndTopLevelModalitiesSupported(){
		String json="{\"data\":["
				+"{\"id\":\"my-model-a\",\"capabilities\":{\"vision\":true}},"
				+"{\"id\":\"my-model-b\",\"capabilities\":{\"vision\":false}},"
				+"{\"id\":\"my-model-c\",\"input_modalities\":[\"text\",\"image\"]},"
				+"{\"id\":\"my-model-d\",\"vision\":true},"
				+"{\"id\":\"my-model-e\",\"supports_vision\":false}"
				+"]}";
		AltTextGeneratorClient.ModelsResult res=AltTextGeneratorClient.parseVisionModels(json);
		assertEquals(Arrays.asList("my-model-a", "my-model-c", "my-model-d"), res.visionModels);
	}

	@Test
	public void openAiMetadataFreeListFiltersToVisionModels(){
		String json="{\"object\":\"list\",\"data\":["
				+"{\"id\":\"gpt-4o\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4o-mini\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4.1-mini\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-5\",\"object\":\"model\"},"
				+"{\"id\":\"o3\",\"object\":\"model\"},"
				+"{\"id\":\"o4-mini\",\"object\":\"model\"},"
				+"{\"id\":\"o1-mini\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-3.5-turbo\",\"object\":\"model\"},"
				+"{\"id\":\"whisper-1\",\"object\":\"model\"},"
				+"{\"id\":\"tts-1-hd\",\"object\":\"model\"},"
				+"{\"id\":\"dall-e-3\",\"object\":\"model\"},"
				+"{\"id\":\"text-embedding-3-large\",\"object\":\"model\"},"
				+"{\"id\":\"omni-moderation-latest\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4o-audio-preview\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4o-realtime-preview\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4o-mini-tts\",\"object\":\"model\"},"
				+"{\"id\":\"gpt-4o-transcribe\",\"object\":\"model\"},"
				+"{\"id\":\"gemini-2.5-flash\",\"object\":\"model\"},"
				+"{\"id\":\"qwen2.5-vl-72b-instruct\",\"object\":\"model\"},"
				+"{\"id\":\"llava:13b\",\"object\":\"model\"},"
				+"{\"id\":\"gemma-3-12b-it\",\"object\":\"model\"},"
				+"{\"id\":\"gemma-3-1b-it\",\"object\":\"model\"}"
				+"]}";
		AltTextGeneratorClient.ModelsResult res=AltTextGeneratorClient.parseVisionModels(json);
		assertEquals(22, res.totalCount);
		assertEquals(Arrays.asList(
				"gemini-2.5-flash",
				"gemma-3-12b-it",
				"gpt-4.1-mini",
				"gpt-4o",
				"gpt-4o-mini",
				"gpt-5",
				"llava:13b",
				"o3",
				"o4-mini",
				"qwen2.5-vl-72b-instruct"
		), res.visionModels);
	}

	@Test
	public void bareJsonArrayModelsListIsAccepted(){
		String json="[{\"id\":\"pixtral-12b\"},{\"id\":\"babbage-002\"}]";
		AltTextGeneratorClient.ModelsResult res=AltTextGeneratorClient.parseVisionModels(json);
		assertEquals(2, res.totalCount);
		assertEquals(Collections.singletonList("pixtral-12b"), res.visionModels);
	}

	@Test(expected=IllegalArgumentException.class)
	public void malformedModelsJsonThrows(){
		AltTextGeneratorClient.parseVisionModels("{not json");
	}

	// --- Prompt presets & custom prompt ---

	@Test
	public void resolvesPromptPresetsAndCustomFallback(){
		assertEquals(AltTextGeneratorClient.DEFAULT_SYSTEM_PROMPT,
				AltTextGeneratorClient.resolveSystemPrompt(null, null));
		assertEquals(AltTextGeneratorClient.DEFAULT_SYSTEM_PROMPT,
				AltTextGeneratorClient.resolveSystemPrompt(GlobalUserPreferences.AltTextPromptStyle.DEFAULT, "ignored"));
		assertEquals(AltTextGeneratorClient.CONCISE_SYSTEM_PROMPT,
				AltTextGeneratorClient.resolveSystemPrompt(GlobalUserPreferences.AltTextPromptStyle.CONCISE, null));
		assertEquals(AltTextGeneratorClient.DETAILED_SYSTEM_PROMPT,
				AltTextGeneratorClient.resolveSystemPrompt(GlobalUserPreferences.AltTextPromptStyle.DETAILED, null));
		assertEquals("Describe like a poet in one line.",
				AltTextGeneratorClient.resolveSystemPrompt(GlobalUserPreferences.AltTextPromptStyle.CUSTOM, "  Describe like a poet in one line.  "));
		assertEquals(AltTextGeneratorClient.DEFAULT_SYSTEM_PROMPT,
				AltTextGeneratorClient.resolveSystemPrompt(GlobalUserPreferences.AltTextPromptStyle.CUSTOM, "   "));
	}

	@Test
	public void buildsChatPayloadWithSelectedSystemPrompt(){
		String customPrompt="Keep alt text under 15 words.";
		String payload=AltTextGeneratorClient.buildChatCompletionsPayload(
				"gpt-4o-mini", "data:image/jpeg;base64,AAAA", null, customPrompt);
		JsonObject root=JsonParser.parseString(payload).getAsJsonObject();
		JsonArray messages=root.getAsJsonArray("messages");
		assertEquals("system", messages.get(0).getAsJsonObject().get("role").getAsString());
		assertEquals(customPrompt, messages.get(0).getAsJsonObject().get("content").getAsString());

		String blankFallback=AltTextGeneratorClient.buildChatCompletionsPayload(
				"gpt-4o-mini", "data:image/jpeg;base64,AAAA", null, "   ");
		JsonObject fallbackRoot=JsonParser.parseString(blankFallback).getAsJsonObject();
		assertEquals(AltTextGeneratorClient.DEFAULT_SYSTEM_PROMPT,
				fallbackRoot.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString());
	}

	// --- Payload building & response parsing ---

	@Test
	public void buildsOpenAiVisionChatPayloadWithLanguageHint(){
		String payload=AltTextGeneratorClient.buildChatCompletionsPayload(
				"gpt-4o-mini", "data:image/jpeg;base64,AAAA", "es");
		JsonObject root=JsonParser.parseString(payload).getAsJsonObject();
		assertEquals("gpt-4o-mini", root.get("model").getAsString());
		// Omit max_tokens so reasoning models (o3/o4/gpt-5) never reject the request
		assertFalse(root.has("max_tokens"));

		JsonArray messages=root.getAsJsonArray("messages");
		assertEquals(2, messages.size());
		assertEquals("system", messages.get(0).getAsJsonObject().get("role").getAsString());

		JsonObject user=messages.get(1).getAsJsonObject();
		assertEquals("user", user.get("role").getAsString());
		JsonArray content=user.getAsJsonArray("content");
		assertEquals(2, content.size());
		assertEquals("text", content.get(0).getAsJsonObject().get("type").getAsString());
		assertTrue(content.get(0).getAsJsonObject().get("text").getAsString().contains("Spanish"));
		assertEquals("image_url", content.get(1).getAsJsonObject().get("type").getAsString());
		assertEquals("data:image/jpeg;base64,AAAA",
				content.get(1).getAsJsonObject().getAsJsonObject("image_url").get("url").getAsString());
	}

	@Test
	public void parsesStringAndArrayContentAndCleansOutput(){
		String stringResp="{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"  \\\"A golden retriever sitting on a wooden porch.\\\"  \"}}]}";
		assertEquals("A golden retriever sitting on a wooden porch.",
				AltTextGeneratorClient.parseGeneratedAltText(stringResp));

		String arrayResp="{\"choices\":[{\"message\":{\"content\":[{\"type\":\"text\",\"text\":\"Line one.\"},{\"type\":\"text\",\"text\":\"Line two.\"}]}}]}";
		assertEquals("Line one.\nLine two.",
				AltTextGeneratorClient.parseGeneratedAltText(arrayResp));
	}

	@Test
	public void truncatesOverlongGeneratedAltTextToMastodonLimit(){
		StringBuilder sb=new StringBuilder();
		for(int i=0;i<2000;i++)
			sb.append('a');
		String resp="{\"choices\":[{\"message\":{\"content\":\""+sb+"\"}}]}";
		String parsed=AltTextGeneratorClient.parseGeneratedAltText(resp);
		assertEquals(ImageDescriptionMetadata.MAX_DESCRIPTION_LENGTH, parsed.length());
	}

	@Test(expected=IllegalArgumentException.class)
	public void blankGeneratedContentThrows(){
		AltTextGeneratorClient.parseGeneratedAltText("{\"choices\":[{\"message\":{\"content\":\"   \"}}]}");
	}

	// --- Error extraction & response capping ---

	@Test
	public void extractsStructuredAndFallbackHttpErrors(){
		assertEquals("Incorrect API key provided (HTTP 401)",
				AltTextGeneratorClient.extractErrorMessage(401, "{\"error\":{\"message\":\"Incorrect API key provided\",\"type\":\"invalid_request_error\"}}"));
		assertEquals("Model does not support images (HTTP 400)",
				AltTextGeneratorClient.extractErrorMessage(400, "{\"error\":\"Model does not support images\"}"));
		assertTrue(AltTextGeneratorClient.extractErrorMessage(401, "").contains("Authentication failed"));
		assertTrue(AltTextGeneratorClient.extractErrorMessage(404, null).contains("404"));
		assertTrue(AltTextGeneratorClient.extractErrorMessage(429, "not json").contains("Rate limit"));
		assertTrue(AltTextGeneratorClient.extractErrorMessage(502, "").contains("Server error"));
	}

	@Test
	public void computeInSampleSizeDownscalesLargeImages(){
		assertEquals(1, AltTextGeneratorClient.computeInSampleSize(800, 600, 1024));
		assertEquals(2, AltTextGeneratorClient.computeInSampleSize(4000, 3000, 1024));
		assertEquals(8, AltTextGeneratorClient.computeInSampleSize(8192, 6144, 1024));
	}

	@Test
	public void readCappedEnforcesMaxSize() throws IOException{
		String ok=AltTextGeneratorClient.readCapped(
				new ByteArrayInputStream("{\"data\":[]}".getBytes(StandardCharsets.UTF_8)), 64);
		assertEquals("{\"data\":[]}", ok);
		boolean threw=false;
		try{
			AltTextGeneratorClient.readCapped(new ByteArrayInputStream(new byte[65]), 64);
		}catch(IOException expected){
			threw=true;
		}
		assertTrue(threw);
	}
}
