package org.joinmastodon.android.ui.views;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Guards against vertical text clipping under Android system font scaling and
 * Mammut's "Enhance text size" (1.15x fontScale) by ensuring sp-scaled text
 * widgets in layout XMLs use wrap_content + minHeight rather than tight fixed
 * dp/dip/px heights.
 */
public class FontScaleLayoutResourcesTest{
	private static final String ANDROID_NS="http://schemas.android.com/apk/res/android";
	private static final Pattern FIXED_DIMEN=Pattern.compile("^(\\d+(?:\\.\\d+)?)(dp|dip|px)$");
	// Covers 16dp..32dp (everything < 36dp) where 11sp..16sp text clips vertically under font scaling.
	private static final double MIN_SAFE_FIXED_HEIGHT=36.0;

	private static final List<String> KEY_LAYOUTS=Arrays.asList(
			"fragment_compose.xml",
			"display_item_inline_status.xml",
			"display_item_header.xml",
			"display_item_header_compact.xml",
			"display_item_header_checkable.xml",
			"item_account_list.xml",
			"fragment_profile.xml"
	);

	private static Path resolveLayoutDir() throws IOException{
		String[] candidates={
				"src/main/res/layout",
				"mastodon/src/main/res/layout",
				"../mastodon/src/main/res/layout",
		};
		for(String candidate : candidates){
			Path p=Paths.get(System.getProperty("user.dir", ".")).resolve(candidate);
			if(Files.isDirectory(p))
				return p;
		}
		throw new IOException("could not locate res/layout from user.dir="+System.getProperty("user.dir"));
	}

	private static DocumentBuilder newXmlBuilder() throws Exception{
		DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		return factory.newDocumentBuilder();
	}

	private static boolean isCheckedTextWidget(String tagName){
		int dot=tagName.lastIndexOf('.');
		String simple=dot>=0 ? tagName.substring(dot+1) : tagName;
		if("ImageButton".equals(simple)
				|| "EditText".equals(simple)
				|| "BackPressEditText".equals(simple)
				|| "ComposeEditText".equals(simple)
				|| "RadioButton".equals(simple)
				|| "CheckBox".equals(simple)
				|| "NachoTextView".equals(simple))
			return false;
		return "TextView".equals(simple)
				|| "LinkedTextView".equals(simple)
				|| "Button".equals(simple)
				|| "ProgressBarButton".equals(simple)
				|| simple.endsWith("TextView")
				|| simple.endsWith("Button");
	}

	private static boolean hasExplicitDpTextSize(Element element){
		String textSize=element.getAttributeNS(ANDROID_NS, "textSize");
		if(textSize==null || textSize.isEmpty())
			return false;
		String trimmed=textSize.trim();
		return trimmed.endsWith("dp") || trimmed.endsWith("dip");
	}

	private static List<String> findViolations(DocumentBuilder builder, Path layoutFile) throws Exception{
		List<String> violations=new ArrayList<>();
		Document doc;
		try(InputStream in=Files.newInputStream(layoutFile)){
			doc=builder.parse(in);
		}
		NodeList nodes=doc.getElementsByTagName("*");
		String fileName=layoutFile.getFileName().toString();
		for(int i=0; i<nodes.getLength(); i++){
			Node node=nodes.item(i);
			if(node.getNodeType()!=Node.ELEMENT_NODE)
				continue;
			Element el=(Element) node;
			String tag=el.getTagName();
			if(!isCheckedTextWidget(tag))
				continue;
			if(hasExplicitDpTextSize(el))
				continue;
			String height=el.getAttributeNS(ANDROID_NS, "layout_height");
			if(height==null || height.isEmpty())
				continue;
			Matcher m=FIXED_DIMEN.matcher(height.trim());
			if(!m.matches())
				continue;
			double value=Double.parseDouble(m.group(1));
			if(value>0.0 && value<MIN_SAFE_FIXED_HEIGHT){
				String id=el.getAttributeNS(ANDROID_NS, "id");
				violations.add(fileName+": <"+tag+(id==null || id.isEmpty() ? "" : " id="+id)+"> has fixed android:layout_height=\""+height+"\" (use wrap_content + android:minHeight instead)");
			}
		}
		return violations;
	}

	@Test
	public void textWidgetsDoNotUseTightFixedDpHeights() throws Exception{
		Path layoutDir=resolveLayoutDir();
		DocumentBuilder builder=newXmlBuilder();
		List<Path> xmlFiles=new ArrayList<>();
		try(Stream<Path> stream=Files.list(layoutDir)){
			stream.filter(p->p.getFileName().toString().endsWith(".xml"))
					.forEach(xmlFiles::add);
		}
		Collections.sort(xmlFiles);
		assertTrue("Expected layout XML files in "+layoutDir, !xmlFiles.isEmpty());

		List<String> allViolations=new ArrayList<>();
		for(Path xmlFile : xmlFiles){
			allViolations.addAll(findViolations(builder, xmlFile));
		}
		if(!allViolations.isEmpty()){
			fail("Found "+allViolations.size()+" text widget(s) with tight fixed layout_height (< "+((int) MIN_SAFE_FIXED_HEIGHT)+"dp):\n"
					+String.join("\n", allViolations));
		}
	}

	@Test
	public void keyLayoutsExistAndPassFontScaleCheck() throws Exception{
		Path layoutDir=resolveLayoutDir();
		DocumentBuilder builder=newXmlBuilder();
		List<String> violations=new ArrayList<>();
		for(String name : KEY_LAYOUTS){
			Path file=layoutDir.resolve(name);
			assertTrue("Expected key layout to exist: "+name, Files.isRegularFile(file));
			violations.addAll(findViolations(builder, file));
		}
		if(!violations.isEmpty()){
			fail("Key layout(s) failed font-scale layout_height check:\n"+String.join("\n", violations));
		}
	}
}
