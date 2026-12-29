package org.joinmastodon.android.fragments;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HashtagTimelineToolbarAndRetryTest{
	private static final String ANDROID_NS="http://schemas.android.com/apk/res/android";

	private static Path resolveSrcMainDir() throws IOException{
		String[] candidates={
				"src/main",
				"mastodon/src/main",
				"../mastodon/src/main",
		};
		for(String candidate : candidates){
			Path p=Paths.get(System.getProperty("user.dir", ".")).resolve(candidate);
			if(Files.isDirectory(p))
				return p;
		}
		throw new IOException("could not locate src/main from user.dir="+System.getProperty("user.dir"));
	}

	private static Document parseXml(String relativePath) throws Exception{
		Path file=resolveSrcMainDir().resolve(relativePath);
		assertTrue("Resource missing: "+relativePath, Files.isRegularFile(file));
		DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		DocumentBuilder builder=factory.newDocumentBuilder();
		try(InputStream in=Files.newInputStream(file)){
			return builder.parse(in);
		}
	}

	private static Element findById(Document doc, String id){
		NodeList all=doc.getElementsByTagName("*");
		for(int i=0;i<all.getLength();i++){
			Element el=(Element) all.item(i);
			if(id.equals(el.getAttributeNS(ANDROID_NS, "id")))
				return el;
		}
		return null;
	}

	@Test
	public void hashtagTimelineMenuDeclaresPinFollowAndMute() throws Exception{
		Document doc=parseXml("res/menu/hashtag_timeline.xml");

		Element pin=findById(doc, "@+id/pin");
		assertNotNull("pin menu item missing", pin);
		assertEquals("@string/sk_pin_timeline", pin.getAttributeNS(ANDROID_NS, "title"));
		assertEquals("@drawable/ic_fluent_pin_24_regular", pin.getAttributeNS(ANDROID_NS, "icon"));
		assertEquals("always", pin.getAttributeNS(ANDROID_NS, "showAsAction"));

		Element follow=findById(doc, "@+id/follow");
		assertNotNull("follow menu item missing", follow);
		assertEquals("@string/follow_user", follow.getAttributeNS(ANDROID_NS, "title"));
		assertEquals("@drawable/ic_fluent_person_add_24_regular", follow.getAttributeNS(ANDROID_NS, "icon"));
		assertEquals("never", follow.getAttributeNS(ANDROID_NS, "showAsAction"));

		Element mute=findById(doc, "@+id/mute");
		assertNotNull("mute menu item missing", mute);
		assertEquals("@string/mute_user", mute.getAttributeNS(ANDROID_NS, "title"));
		assertEquals("@drawable/ic_fluent_speaker_off_24_regular", mute.getAttributeNS(ANDROID_NS, "icon"));
		assertEquals("never", mute.getAttributeNS(ANDROID_NS, "showAsAction"));
	}

	@Test
	public void hashtagHeaderLayoutDeclaresInlineRetryButton() throws Exception{
		Document doc=parseXml("res/layout/header_hashtag_timeline.xml");

		Element retryBtn=findById(doc, "@+id/retry_btn");
		assertNotNull("retry_btn missing from header_hashtag_timeline.xml", retryBtn);
		assertEquals("@string/retry", retryBtn.getAttributeNS(ANDROID_NS, "text"));
		assertEquals("@style/Widget.Mastodon.M3.Button.Outlined", retryBtn.getAttribute("style"));
		assertEquals("gone", retryBtn.getAttributeNS(ANDROID_NS, "visibility"));
	}

	@Test
	public void computeToolbarTitleAlphaHandlesScrollBoundsAndZeroHeight(){
		assertEquals(1f, HashtagTimelineFragment.computeToolbarTitleAlpha(1, 0, 100), 0.0001f);
		assertEquals(1f, HashtagTimelineFragment.computeToolbarTitleAlpha(2, -50, 0), 0.0001f);
		assertEquals(0f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, -50, 0), 0.0001f);
		assertEquals(0f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, -50, -10), 0.0001f);
		assertEquals(0f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, 0, 100), 0.0001f);
		assertEquals(0f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, 20, 100), 0.0001f);
		assertEquals(0.5f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, -50, 100), 0.0001f);
		assertEquals(1f, HashtagTimelineFragment.computeToolbarTitleAlpha(0, -150, 100), 0.0001f);
	}

	@Test
	public void resolveHeaderStateHandlesLoadingErrorRetryAndLoaded(){
		assertEquals(HashtagTimelineFragment.HeaderState.LOADING,
				HashtagTimelineFragment.resolveHeaderState(false, true, false));
		assertEquals(HashtagTimelineFragment.HeaderState.ERROR,
				HashtagTimelineFragment.resolveHeaderState(false, false, true));
		assertEquals(HashtagTimelineFragment.HeaderState.LOADING,
				HashtagTimelineFragment.resolveHeaderState(false, true, true));
		assertEquals(HashtagTimelineFragment.HeaderState.LOADED,
				HashtagTimelineFragment.resolveHeaderState(true, false, false));
		assertEquals(HashtagTimelineFragment.HeaderState.LOADED,
				HashtagTimelineFragment.resolveHeaderState(true, false, true));
		assertEquals(HashtagTimelineFragment.HeaderState.LOADED,
				HashtagTimelineFragment.resolveHeaderState(true, true, false));
	}
}
