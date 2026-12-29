package org.joinmastodon.android.fragments;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

public class NotificationsListFilterPolicyTest{
	private static final String ANDROID_NS="http://schemas.android.com/apk/res/android";

	@Test
	public void filterTypesMenuItemIsScopedToAllTab(){
		assertTrue(NotificationsListFragment.shouldShowFilterTypesMenuItem(false));
		assertFalse(NotificationsListFragment.shouldShowFilterTypesMenuItem(true));
	}

	@Test
	public void hasMoreNotificationsUsesNextMaxIdAndPreventsCursorLoop(){
		assertTrue(NotificationsListFragment.hasMoreNotifications("100", null));
		assertTrue(NotificationsListFragment.hasMoreNotifications("99", "100"));
		assertFalse(NotificationsListFragment.hasMoreNotifications(null, null));
		assertFalse(NotificationsListFragment.hasMoreNotifications("", null));
		assertFalse(NotificationsListFragment.hasMoreNotifications("100", "100"));
	}

	@Test
	public void autoAdvanceEmptyPageIsBoundedAndScopedToFilteredAllTab(){
		assertTrue(NotificationsListFragment.shouldAutoAdvanceEmptyPage(false, true, true, true, 0));
		assertTrue(NotificationsListFragment.shouldAutoAdvanceEmptyPage(
				false, true, true, true, NotificationsListFragment.MAX_AUTO_EMPTY_PAGES-1));
		// Stops at the safety cap
		assertFalse(NotificationsListFragment.shouldAutoAdvanceEmptyPage(
				false, true, true, true, NotificationsListFragment.MAX_AUTO_EMPTY_PAGES));
		// Never auto-advances on Mentions, without active filter, on non-empty page, or when server ended
		assertFalse(NotificationsListFragment.shouldAutoAdvanceEmptyPage(true, true, true, true, 0));
		assertFalse(NotificationsListFragment.shouldAutoAdvanceEmptyPage(false, false, true, true, 0));
		assertFalse(NotificationsListFragment.shouldAutoAdvanceEmptyPage(false, true, false, true, 0));
		assertFalse(NotificationsListFragment.shouldAutoAdvanceEmptyPage(false, true, true, false, 0));
	}

	@Test
	public void filteredEmptyStateRequiresAllTabEmptyDataAndActiveFilter(){
		assertTrue(NotificationsListFragment.shouldShowFilteredEmptyState(false, true, true));
		assertFalse(NotificationsListFragment.shouldShowFilteredEmptyState(true, true, true));
		assertFalse(NotificationsListFragment.shouldShowFilteredEmptyState(false, false, true));
		assertFalse(NotificationsListFragment.shouldShowFilteredEmptyState(false, true, false));
	}

	@Test
	public void notificationFilterMenuAndStringsAreDistinctAndComplete() throws Exception{
		Path srcMain=resolveSrcMainDir();
		Map<String, String> moStrings=parseStrings(srcMain.resolve("res/values/strings_mo.xml"));
		Map<String, String> baseStrings=parseStrings(srcMain.resolve("res/values/strings.xml"));

		String typeFilterLabel=moStrings.get("mo_filter_notifications");
		String policyFilterLabel=baseStrings.get("filter_notifications");
		assertNotNull(typeFilterLabel);
		assertNotNull(policyFilterLabel);
		assertNotEquals(typeFilterLabel, policyFilterLabel);
		assertTrue("Type filter label should mention types: "+typeFilterLabel,
				typeFilterLabel.toLowerCase().contains("type"));

		String supportingText=moStrings.get("mo_notification_filter_supporting_text");
		assertNotNull(supportingText);
		assertTrue(supportingText.toLowerCase().contains("safety"));
		assertTrue(supportingText.toLowerCase().contains("moderation"));

		assertNotNull(moStrings.get("mo_notification_filter_reset"));
		assertNotNull(moStrings.get("mo_notification_filter_min_one"));
		assertNotNull(moStrings.get("mo_notifications_empty_filtered"));

		Document menuDoc=parseXml(srcMain.resolve("res/menu/notifications.xml"));
		Element filterTypesItem=findById(menuDoc, "@+id/filter_types");
		Element policyFiltersItem=findById(menuDoc, "@+id/filters");
		assertNotNull(filterTypesItem);
		assertNotNull(policyFiltersItem);
		assertNotEquals(
				filterTypesItem.getAttributeNS(ANDROID_NS, "title"),
				policyFiltersItem.getAttributeNS(ANDROID_NS, "title"));
	}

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

	private static Document parseXml(Path file) throws Exception{
		assertTrue("Missing file: "+file, Files.isRegularFile(file));
		DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		DocumentBuilder builder=factory.newDocumentBuilder();
		try(InputStream in=Files.newInputStream(file)){
			return builder.parse(in);
		}
	}

	private static Map<String, String> parseStrings(Path file) throws Exception{
		Document doc=parseXml(file);
		NodeList nodes=doc.getElementsByTagName("string");
		Map<String, String> result=new HashMap<>();
		for(int i=0;i<nodes.getLength();i++){
			Element el=(Element) nodes.item(i);
			result.put(el.getAttribute("name"), el.getTextContent());
		}
		return result;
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
}
