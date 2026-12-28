package org.joinmastodon.android.ui;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class M3LoadingDialogResourcesTest{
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

	private static Document parseLayout(String fileName) throws Exception{
		Path layout=resolveSrcMainDir().resolve("res/layout").resolve(fileName);
		assertTrue("Layout missing: "+fileName, Files.isRegularFile(layout));
		DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		DocumentBuilder builder=factory.newDocumentBuilder();
		try(InputStream in=Files.newInputStream(layout)){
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
	public void indeterminateLayoutUsesM3Attributes() throws Exception{
		Document doc=parseLayout("dialog_progress_indeterminate.xml");
		Element progressBar=findById(doc, "@+id/progress_bar");
		Element message=findById(doc, "@+id/message");

		assertNotNull("progress_bar view missing", progressBar);
		assertNotNull("message view missing", message);
		assertEquals("true", progressBar.getAttributeNS(ANDROID_NS, "indeterminate"));
		assertEquals("?colorM3Primary", progressBar.getAttributeNS(ANDROID_NS, "indeterminateTint"));
		assertEquals("wrap_content", message.getAttributeNS(ANDROID_NS, "layout_height"));
		assertEquals("@style/m3_body_medium", message.getAttributeNS(ANDROID_NS, "textAppearance"));
		assertEquals("?colorM3OnSurface", message.getAttributeNS(ANDROID_NS, "textColor"));
	}

	@Test
	public void horizontalLayoutUsesM3Attributes() throws Exception{
		Document doc=parseLayout("dialog_progress_horizontal.xml");
		Element progressBar=findById(doc, "@+id/progress_bar");
		Element message=findById(doc, "@+id/message");

		assertNotNull("progress_bar view missing", progressBar);
		assertNotNull("message view missing", message);
		assertEquals("?android:attr/progressBarStyleHorizontal", progressBar.getAttribute("style"));
		assertEquals("false", progressBar.getAttributeNS(ANDROID_NS, "indeterminate"));
		assertEquals("?colorM3Primary", progressBar.getAttributeNS(ANDROID_NS, "progressTint"));
		assertEquals("?colorM3SurfaceVariant", progressBar.getAttributeNS(ANDROID_NS, "progressBackgroundTint"));
		assertEquals("wrap_content", message.getAttributeNS(ANDROID_NS, "layout_height"));
		assertEquals("@style/m3_body_medium", message.getAttributeNS(ANDROID_NS, "textAppearance"));
		assertEquals("?colorM3OnSurface", message.getAttributeNS(ANDROID_NS, "textColor"));
	}

	@Test
	public void clampProgressBoundsValues(){
		assertEquals(0, M3LoadingDialog.clampProgress(-5, 10));
		assertEquals(0, M3LoadingDialog.clampProgress(0, 10));
		assertEquals(4, M3LoadingDialog.clampProgress(4, 10));
		assertEquals(10, M3LoadingDialog.clampProgress(10, 10));
		assertEquals(10, M3LoadingDialog.clampProgress(25, 10));
		assertEquals(0, M3LoadingDialog.clampProgress(3, 0));
		assertEquals(0, M3LoadingDialog.clampProgress(3, -2));
	}

	@Test
	public void noDeprecatedProgressDialogReferencesRemainInMainSources() throws Exception{
		Path javaDir=resolveSrcMainDir().resolve("java");
		Pattern deprecatedClassPattern=Pattern.compile("\\bProgressDialog\\b");
		List<String> offenders=new ArrayList<>();
		try(Stream<Path> files=Files.walk(javaDir)){
			List<Path> javaFiles=files.filter(p->p.toString().endsWith(".java")).toList();
			for(Path file : javaFiles){
				String content=new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
				if(deprecatedClassPattern.matcher(content).find()){
					offenders.add(javaDir.relativize(file).toString());
				}
			}
		}
		assertTrue("Unexpected ProgressDialog references in: "+offenders, offenders.isEmpty());
	}
}
