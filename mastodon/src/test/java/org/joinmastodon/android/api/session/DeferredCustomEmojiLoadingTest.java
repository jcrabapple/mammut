package org.joinmastodon.android.api.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import org.joinmastodon.android.api.gson.IsoInstantTypeAdapter;
import org.joinmastodon.android.api.gson.IsoLocalDateTypeAdapter;
import org.joinmastodon.android.api.session.AccountSessionManager.CustomEmojiLoader;
import org.joinmastodon.android.api.session.AccountSessionManager.EmojiLoadState;
import org.joinmastodon.android.model.Emoji;
import org.joinmastodon.android.model.EmojiCategory;
import org.joinmastodon.android.model.Instance;
import org.joinmastodon.android.model.InstanceV1;
import org.joinmastodon.android.model.InstanceV2;
import org.junit.Test;

import java.lang.reflect.Type;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class DeferredCustomEmojiLoadingTest{

	private static final Gson GSON=new GsonBuilder()
			.disableHtmlEscaping()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.registerTypeAdapter(Instant.class, new IsoInstantTypeAdapter())
			.registerTypeAdapter(LocalDate.class, new IsoLocalDateTypeAdapter())
			.create();

	private static final String INSTANCE_V2_JSON="{\"domain\":\"mastodon.social\",\"title\":\"Mastodon\","
			+"\"version\":\"4.3.0\",\"configuration\":{\"statuses\":{\"max_characters\":500}}}";
	private static final String INSTANCE_V1_JSON="{\"uri\":\"old.example\",\"title\":\"Old\","
			+"\"version\":\"3.5.0\",\"max_toot_chars\":500}";

	@Test
	public void readInstanceInfoSqlOmitsEmojisColumnAndLength(){
		String sql=CustomEmojiLoader.READ_INSTANCE_INFO_SQL;
		String lower=sql.toLowerCase(Locale.US);

		assertTrue("Expected domain column in startup query", lower.contains("domain"));
		assertTrue("Expected instance_obj column in startup query", lower.contains("instance_obj"));
		assertTrue("Expected last_updated column in startup query", lower.contains("last_updated"));
		assertTrue("Expected version column in startup query", lower.contains("version"));

		assertFalse("Startup query must not select emojis column: "+sql, lower.contains("emojis"));
		assertFalse("Startup query must not call substr on emojis: "+sql, lower.contains("substr"));
		assertFalse("Startup query must not evaluate length(emojis): "+sql, lower.contains("length("));
	}

	@Test
	public void startupParsesInstanceV1AndV2Synchronously(){
		Instance v2=CustomEmojiLoader.parseInstance(GSON, INSTANCE_V2_JSON, 2);
		assertTrue(v2 instanceof InstanceV2);
		assertEquals("mastodon.social", v2.getDomain());

		Instance v1=CustomEmojiLoader.parseInstance(GSON, INSTANCE_V1_JSON, 1);
		assertTrue(v1 instanceof InstanceV1);
		assertEquals("old.example", v1.getDomain());
	}

	@Test
	public void concurrentCallersCoalesceIntoSingleBackgroundLoadPerDomain() throws Exception{
		ConcurrentHashMap<String, EmojiLoadState> states=new ConcurrentHashMap<>();
		int threads=16;
		ExecutorService pool=Executors.newFixedThreadPool(threads);
		CountDownLatch ready=new CountDownLatch(threads);
		CountDownLatch start=new CountDownLatch(1);
		CountDownLatch done=new CountDownLatch(threads);
		AtomicInteger startedLoads=new AtomicInteger();

		try{
			for(int i=0; i<threads; i++){
				final String domainVariant=(i%2==0) ? "Mastodon.Social" : "mastodon.social";
				pool.submit(()->{
					ready.countDown();
					try{
						start.await(5, TimeUnit.SECONDS);
						if(CustomEmojiLoader.tryBeginEmojiLoad(domainVariant, states)){
							startedLoads.incrementAndGet();
						}
					}catch(InterruptedException ignored){
					}finally{
						done.countDown();
					}
				});
			}
			assertTrue(ready.await(5, TimeUnit.SECONDS));
			start.countDown();
			assertTrue(done.await(5, TimeUnit.SECONDS));
		}finally{
			pool.shutdownNow();
		}

		assertEquals("Concurrent callers must coalesce into one load", 1, startedLoads.get());
		assertEquals(EmojiLoadState.LOADING, states.get("mastodon.social"));
		assertFalse("Loaded/loading domain must not start another load",
				CustomEmojiLoader.tryBeginEmojiLoad("mastodon.social", states));
	}

	@Test
	public void diskLoadCompletionPopulatesEmojisUpdatesTimestampAndPostsEvent(){
		ConcurrentHashMap<String, List<EmojiCategory>> customEmojis=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, EmojiLoadState> states=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, Long> lastUpdatedMap=new ConcurrentHashMap<>();
		List<String> postedEvents=new ArrayList<>();

		assertTrue(CustomEmojiLoader.tryBeginEmojiLoad("Example.Social", states));
		assertEquals(EmojiLoadState.LOADING, states.get("example.social"));

		Emoji visibleB=makeEmoji("blobcat", "Cats", true);
		Emoji visibleA=makeEmoji("awoo", "Animals", true);
		Emoji hidden=makeEmoji("secret", "Animals", false);
		long ts=1_700_000_000_000L;

		boolean applied=CustomEmojiLoader.completeDiskEmojiLoad(
				"Example.Social",
				List.of(visibleB, visibleA, hidden),
				ts,
				customEmojis,
				states,
				lastUpdatedMap,
				postedEvents::add);

		assertTrue(applied);
		assertEquals(EmojiLoadState.LOADED, states.get("example.social"));
		assertEquals(Long.valueOf(ts), lastUpdatedMap.get("example.social"));
		assertEquals(List.of("example.social"), postedEvents);

		List<EmojiCategory> categories=customEmojis.get("example.social");
		assertNotNull(categories);
		assertEquals(2, categories.size());
		assertEquals("Animals", categories.get(0).title);
		assertEquals(1, categories.get(0).emojis.size());
		assertEquals("awoo", categories.get(0).emojis.get(0).shortcode);
		assertEquals("Cats", categories.get(1).title);
	}

	@Test
	public void diskLoadWithMissingEmojisClearsStaleTimestampAndStillPostsEvent(){
		ConcurrentHashMap<String, List<EmojiCategory>> customEmojis=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, EmojiLoadState> states=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, Long> lastUpdatedMap=new ConcurrentHashMap<>();
		List<String> postedEvents=new ArrayList<>();

		lastUpdatedMap.put("empty.social", 1_700_000_000_000L);
		assertTrue(CustomEmojiLoader.tryBeginEmojiLoad("empty.social", states));

		boolean applied=CustomEmojiLoader.completeDiskEmojiLoad(
				"empty.social",
				null,
				1_700_000_000_000L,
				customEmojis,
				states,
				lastUpdatedMap,
				postedEvents::add);

		assertTrue(applied);
		assertEquals(EmojiLoadState.LOADED, states.get("empty.social"));
		assertNull("Missing emojis must clear lastUpdated so instance info can refresh",
				lastUpdatedMap.get("empty.social"));
		assertNull(customEmojis.get("empty.social"));
		assertEquals(List.of("empty.social"), postedEvents);
	}

	@Test
	public void diskLoadDoesNotOverwriteFresherNetworkLoad(){
		ConcurrentHashMap<String, List<EmojiCategory>> customEmojis=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, EmojiLoadState> states=new ConcurrentHashMap<>();
		ConcurrentHashMap<String, Long> lastUpdatedMap=new ConcurrentHashMap<>();
		List<String> postedEvents=new ArrayList<>();

		assertTrue(CustomEmojiLoader.tryBeginEmojiLoad("race.social", states));

		long networkTs=2_000_000_000_000L;
		CustomEmojiLoader.completeNetworkEmojiLoad(
				"race.social",
				List.of(makeEmoji("fresh", "New", true)),
				networkTs,
				customEmojis,
				states,
				lastUpdatedMap);

		boolean applied=CustomEmojiLoader.completeDiskEmojiLoad(
				"race.social",
				List.of(makeEmoji("stale", "Old", true)),
				1_000_000_000_000L,
				customEmojis,
				states,
				lastUpdatedMap,
				postedEvents::add);

		assertFalse("Stale disk load finishing after network load must be ignored", applied);
		assertEquals(Long.valueOf(networkTs), lastUpdatedMap.get("race.social"));
		assertEquals("fresh", customEmojis.get("race.social").get(0).emojis.get(0).shortcode);
		assertTrue(postedEvents.isEmpty());
	}

	@Test
	public void startupMetadataParseIsSignificantlyFasterThanEagerMultiMegabyteEmojiParse(){
		// Build a realistic large-instance emoji catalog (~5,000 custom emojis, >1 MB JSON).
		List<Emoji> catalog=new ArrayList<>(5000);
		for(int i=0; i<5000; i++){
			catalog.add(makeEmoji("custom_emoji_"+i, "Category "+(i%25), true));
		}
		String emojisJson=GSON.toJson(catalog);
		assertTrue("Expected multi-megabyte or >1MB emoji JSON payload, got "+emojisJson.length()+" chars",
				emojisJson.length()>1_000_000);

		Type listType=new TypeToken<List<Emoji>>(){}.getType();

		// Warm up JIT/Gson adapters
		CustomEmojiLoader.parseInstance(GSON, INSTANCE_V2_JSON, 2);
		GSON.fromJson("[{\"shortcode\":\"w\",\"url\":\"https://e/w.png\",\"static_url\":\"https://e/w.png\",\"visible_in_picker\":true}]", listType);

		int iterations=5;
		long eagerStart=System.nanoTime();
		for(int i=0; i<iterations; i++){
			CustomEmojiLoader.parseInstance(GSON, INSTANCE_V2_JSON, 2);
			List<Emoji> parsed=GSON.fromJson(emojisJson, listType);
			List<EmojiCategory> grouped=CustomEmojiLoader.groupCustomEmojis(parsed);
			assertEquals(25, grouped.size());
		}
		long eagerNs=System.nanoTime()-eagerStart;

		long deferredStart=System.nanoTime();
		for(int i=0; i<iterations; i++){
			Instance inst=CustomEmojiLoader.parseInstance(GSON, INSTANCE_V2_JSON, 2);
			assertNotNull(inst);
		}
		long deferredNs=System.nanoTime()-deferredStart;

		assertTrue("Expected deferred metadata-only startup ("+deferredNs+" ns) to be much faster than eager emoji parsing ("+eagerNs+" ns)",
				deferredNs*5<eagerNs);
	}

	private static Emoji makeEmoji(String shortcode, String category, boolean visibleInPicker){
		Emoji e=new Emoji();
		e.shortcode=shortcode;
		e.url="https://cdn.example.social/custom_emojis/images/000/000/"+shortcode+".png";
		e.staticUrl="https://cdn.example.social/custom_emojis/images/000/000/"+shortcode+"_static.png";
		e.category=category;
		e.visibleInPicker=visibleInPicker;
		return e;
	}
}
