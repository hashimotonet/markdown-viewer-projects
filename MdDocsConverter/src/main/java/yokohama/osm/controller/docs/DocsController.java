package yokohama.osm.controller.docs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

/**
 * ドキュメントコントローラー
 * 
 * @author Osamu Hashimoto
 */
@Controller
public class DocsController {
	
    @Value("${document.directory:./documentation}")
    private String documentDirectory;
	
	private static final String DOCUMENT_FOOTER = "文書名：\n"
			+ "版数：{1.0}\n"
			+ "文書管理区分：{外秘}\n"
			+ "著作権表示：Copyright © {2026} {Trademark}\n"
			+ "取扱条件：{権利者の許可なく複製・転載・再配布を禁止}\n"
			+ "対象製品：{ProductName}\n"
			+ "対象バージョン：{1.0.0-SNAPSHOT}\n";

	/**
	 * ドキュメント表示
	 * 
	 * @param path ドキュメントパス
	 * @return ドキュメントのレスポンス
	 * @throws IOException ファイル読み込みエラー
	 */
	@GetMapping(value = "/documentation/{*path}")
	@ResponseBody
	public ResponseEntity<?> view(@PathVariable String path) throws IOException {

	    // 先頭の / を除去
	    path = path.startsWith("/") ? path.substring(1) : path;

	    Path file = Paths.get(documentDirectory, path).normalize();

	    if (!Files.exists(file) || !file.startsWith(Paths.get(documentDirectory).normalize())) {
	        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
	    }

	    String content = "";
	    
	    
	    String suffix = path.substring(path.lastIndexOf(".") + 1).toLowerCase();
	    
	    switch (suffix) {
	    
	        case "html":
		        
	        	content = Files.readString(file);

		        return ResponseEntity.ok()
	                    .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
	                    .body(content);
	        
	        case "css":
		        
	        	content = Files.readString(file);

	            return ResponseEntity.ok()
	                    .contentType(MediaType.parseMediaType("text/css"))
	                    .body(content);
	        
	        case "js":
		        
	        	content = Files.readString(file);

	            return ResponseEntity.ok()
	                    .contentType(MediaType.parseMediaType("application/javascript"))
	                    .body(content);
	        
	        case "md":
	            List<Extension> extensions = List.of(TablesExtension.create());

	            Parser parser = Parser.builder()
	                    .extensions(extensions)
	                    .build();

		        
	        	content = Files.readString(file);

	            Node document = parser.parse(content);

	            HtmlRenderer renderer = HtmlRenderer.builder()
	                    .extensions(extensions)
	                    .build();

	            content = """
	                    <html>
	                    <head>
	                        <meta charset="utf-8">
	                        <meta name="viewport" content="width=device-width, initial-scale=1.0">
	                        <link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/github-markdown-css/5.9.0/github-markdown-light.css" integrity="sha512-98hvadaWaBkOocoSiv9fsCWjARw76ouFE7C6hSV3Rtf1urCwQbn5QiDMGJwo+g1pa/Z/2P8qIlNf/TEs+L6bDg==" crossorigin="anonymous" referrerpolicy="no-referrer">
	                    </head>
	                    <body class="markdown-body">
	                    """ +
	                    renderer.render(document) +
	                    "<pre>" + DOCUMENT_FOOTER + "</pre>" +
	                    """
	                    </body>
	                    </html>
	                    """;
	            break;
	            
	        default:
	            
	        	// バイナリファイルの場合は displayBinary メソッドを呼び出す
	            return displayBinary(file.toString());
	            
	    }

	    return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(content);

	}
	
	/**
	 * バイナリファイルを返す
	 * 
	 * @param path ファイルパス
	 * @return バイナリファイルのレスポンス
	 * @throws IOException ファイル読み込みエラー
	 */
	public ResponseEntity<byte[]> displayBinary(String path) throws IOException {
		
		Path file = Paths.get(documentDirectory, path);

		byte[] content = Files.readAllBytes(file);

		String mimeType = Files.probeContentType(file);

		MediaType mediaType = mimeType != null
		        ? MediaType.parseMediaType(mimeType)
		        : MediaType.APPLICATION_OCTET_STREAM;

		return ResponseEntity.ok()
		        .contentType(mediaType)
		        .body(content);
	}
	
}
