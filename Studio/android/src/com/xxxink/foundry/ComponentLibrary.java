package com.xxxink.foundry;

/** Safe built-in markup. No widget can request a privileged native operation. */
final class ComponentLibrary {
    static final String[] LABELS={"Living Gallery","Rabbit Hole","Archive Time Machine","Build Your Own Exhibition",
        "Instant Licensing Desk","Secret Exhibition","Living Zine","Commission Workbench","Digital Wheatpaste Wall",
        "Continuous Manuscript","Underground Reading Room","Personalized Pitch Portal"};
    static String component(int index,String content){
        String heading="<h2>"+LABELS[index]+"</h2>";
        String data=content.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;");
        String body;
        switch(index){
            case 1: case 5:case 10:body="<details><summary>Open collection</summary><p>"+data+"</p></details>";break;
            case 2:body="<ol><li>"+data+"</li></ol>";break;
            case 3:case 0:body="<div class=\"grid\"><article>"+data+"</article></div>";break;
            case 6:case 8:case 9:body="<article><p>"+data+"</p></article>";break;
            default:body="<p>"+data+"</p>";break;
        }
        return "<section class=\"foundry-widget\" data-foundry-component=\""+index+"@1\">"+heading+body+"</section>";
    }
}
