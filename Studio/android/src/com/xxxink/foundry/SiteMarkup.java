package com.xxxink.foundry;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.regex.*;

/** Source-range edits preserve unrelated bytes, including original scripts and comments. */
final class SiteMarkup {
    private static final Set<String> VOID=new HashSet<>(Arrays.asList("area","base","br","col","embed","hr","img","input","link","meta","param","source","track","wbr"));
    private static final Set<String> RAW=new HashSet<>(Arrays.asList("script","style","title","textarea","iframe","noscript"));
    private static final Pattern TAG=Pattern.compile("^<\\s*(/?)\\s*([A-Za-z][A-Za-z0-9:-]*)");
    private static final Pattern ATTR=Pattern.compile("([A-Za-z_:][A-Za-z0-9_:.\\-]*)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+)))?");
    private static final Set<String> EDIT=new HashSet<>(Arrays.asList("color","background-color","font-size","padding","margin","gap","width","height","max-width","text-align","border-radius","display"));
    static final class Node {
        final int start,open,line;
        final String tag;
        final Map<String,String> attributes=new TreeMap<>();
        int close=-1,end;
        Node(String tag,int start,int open,int line){
            this.tag=tag;this.start=start;this.open=open;this.line=line;this.end=open;
        }
    }
    final String source;
    final ArrayList<Node> nodes=new ArrayList<>();
    SiteMarkup(String source) throws IOException {
        this.source=source;
        if(source.length()>DraftStore.MAX_TEXT)throw new IOException("HTML too large");
        parse();
    }
    private void parse()throws IOException {
        Deque<Node> stack=new ArrayDeque<>();
        int index=0,line=1,counted=0;
        while((index=source.indexOf('<',index))>=0){
            for(;counted<index;counted++)if(source.charAt(counted)=='\n')line++;
            if(source.startsWith("<!--",index)){
                int stop=source.indexOf("-->",index+4);if(stop<0)break;
                index=stop+3;continue;
            }
            Matcher m=TAG.matcher(source);
            m.region(index,source.length());
            if(!m.lookingAt()){index++;continue;}
            int end=endTag(m.end());
            if(end<0)break;
            String tag=m.group(2).toLowerCase(Locale.ROOT);
            if(!m.group(1).isEmpty()){
                if(stack.stream().anyMatch(n->n.tag.equals(tag))){
                    while(!stack.isEmpty()){
                        Node n=stack.pop();
                        if(n.tag.equals(tag)){n.close=index;n.end=end;break;}
                    }
                }
            }else{
                Node n=new Node(tag,index,end,line);
                Matcher fields=ATTR.matcher(source.substring(m.end(),end-1));
                while(fields.find()){
                    String value=fields.group(2)!=null?fields.group(2):fields.group(3)!=null?fields.group(3):fields.group(4);
                    n.attributes.putIfAbsent(fields.group(1).toLowerCase(Locale.ROOT),value==null?"":value);
                }
                if(nodes.size()>=25000)throw new IOException("Too many HTML elements for this editor");
                nodes.add(n);
                if(RAW.contains(tag)){
                    Matcher stop=Pattern.compile("(?i)</\\s*"+tag+"\\s*>").matcher(source);
                    if(!stop.find(end))break;
                    n.close=stop.start();n.end=stop.end();index=n.end;continue;
                }
                if(!VOID.contains(tag)&&!source.substring(index,end).endsWith("/>"))stack.push(n);
            }
            index=end;
        }
    }
    private int endTag(int at){
        char quote=0;
        while(at<source.length()){
            char c=source.charAt(at++);
            if(quote!=0){if(c==quote)quote=0;}
            else if(c=='\''||c=='"')quote=c;
            else if(c=='>')return at;
        }
        return -1;
    }
    Node node(int id)throws IOException{
        if(id<0||id>=nodes.size())throw new IOException("Select an element in the preview");
        Node n=nodes.get(id);
        if(RAW.contains(n.tag)||Arrays.asList("html","head","meta","link","base","form").contains(n.tag))
            throw new IOException("This element can be edited in Source");
        return n;
    }
    private String replace(int from,int to,String value){return source.substring(0,from)+value+source.substring(to);}
    private static String esc(String value){return value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");}
    String text(int id,String value)throws IOException{
        Node node=node(id);
        if(node.close<0||source.substring(node.open,node.close).contains("<"))
            throw new IOException("Select a text leaf to preserve nested elements");
        if(value.length()>12000)throw new IOException("Text is too long");
        return replace(node.open,node.close,esc(value));
    }
    String style(int id,String property,String value,int width)throws IOException {
        Node n=node(id);
        if(!EDIT.contains(property)||value.length()>80||!value.matches("[#A-Za-z0-9 .,%()\\-]+"))throw new IOException("Unsupported CSS value");
        String css=property+":"+value;
        if(width>0){
            if(width!=390&&width!=768&&width!=1024)throw new IOException("Invalid breakpoint");
            String key="fd-"+UUID.randomUUID().toString().substring(0,12);
            String tagged=insertAttribute(n,"data-foundry-key",key);
            String rule="<style>@media(max-width:"+width+"px){[data-foundry-key=\""+key+"\"]{"+css+"!important}}</style>";
            int head=tagged.toLowerCase(Locale.ROOT).indexOf("</head>");
            return head<0?tagged+rule:tagged.substring(0,head)+rule+tagged.substring(head);
        }
        String existing=n.attributes.get("style");
        if(existing==null)return insertAttribute(n,"style",css);
        String opening=source.substring(n.start,n.open);
        Matcher style=Pattern.compile("(?is)(\\sstyle\\s*=\\s*)(\"[^\"]*\"|'[^']*'|[^\\s>]+)").matcher(opening);
        if(!style.find())throw new IOException("Use Source to edit this style attribute");
        String raw=style.group(2);
        boolean quoted=raw.startsWith("\"")||raw.startsWith("'");
        String old=quoted?raw.substring(1,raw.length()-1):raw;
        return replace(n.start+style.start(2),n.start+style.end(2),"\""+old.replace("\"","&quot;")+";"+css+"\"");
    }
    private String insertAttribute(Node n,String attr,String value){
        int insert=n.open-(source.charAt(n.open-2)=='/'?2:1);
        return replace(insert,insert," "+attr+"=\""+esc(value)+"\"");
    }
    String move(int from,int to,boolean nest)throws IOException{
        Node picked=node(from),target=node(to);
        if(picked==target||picked.close<0||picked.tag.equals("body")||
            (target.start>=picked.start&&target.start<picked.end)||
            (target.start<picked.start&&target.end>=picked.end&&!nest))
            throw new IOException("Move requires a complete element and a destination outside it");
        if(nest&&(target.close<0||VOID.contains(target.tag)))throw new IOException("Choose a container");
        int index=nest?target.close:target.start;
        if(index>=picked.start&&index<picked.end)throw new IOException("Cannot move into itself");
        String slice=source.substring(picked.start,picked.end);
        String rest=replace(picked.start,picked.end,"");
        if(index>=picked.end)index-=slice.length();
        return rest.substring(0,index)+slice+rest.substring(index);
    }
    String insert(int id,String markup)throws IOException{
        Node n=node(id);
        if(n.close<0)throw new IOException("Select a container");
        return replace(n.close,n.close,markup);
    }
    String preview(String marker){
        StringBuilder annotated=new StringBuilder(source);
        for(int i=nodes.size()-1;i>=0;i--){
            Node n=nodes.get(i);
            if(!RAW.contains(n.tag)&&!Arrays.asList("base","meta","link").contains(n.tag)){
                int at=n.open-(source.charAt(n.open-2)=='/'?2:1);
                annotated.insert(at," "+marker+"=\""+i+"\"");
            }
        }
        return annotated.toString();
    }
    List<String> localLinks(String current){
        Set<String> links=new LinkedHashSet<>();
        for(Node node:nodes)for(String field:Arrays.asList("href","src","data-src")){
            String value=node.attributes.get(field);
            if(value==null||value.isEmpty()||value.startsWith("#")||value.startsWith("//"))continue;
            try{
                URI parsed=URI.create(value.replace(" ","%20"));
                if(parsed.isAbsolute()||parsed.getPath().isEmpty())continue;
                URI path=URI.create("/"+current.replace(" ","%20")).resolve(parsed);
                String dest=path.getPath();if(dest==null||!dest.startsWith("/"))continue;
                if(dest.endsWith("/"))dest+="index.html";
                links.add(dest.substring(1));
            }catch(IllegalArgumentException ignored){}
        }
        return new ArrayList<>(links);
    }
}
