package com.mediatrace.mobile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 轻量广告拦截引擎（纯 Java），实现 AdGuard / Adblock Plus 规则的常用子集：
 * 域名拦截（||domain^）、例外放行（@@||domain^）、通配符模式（* ^ |）、$third-party 等少量选项、
 * 通用与域名限定的元素隐藏（##selector / example.com##selector）。
 * 与鸿蒙端 ets/core/AdBlocker.ets 行为保持一致。
 */
public class AdBlocker {
    private static final String SEPARATOR = "(?:[^a-z0-9_.%-]|$)";

    private static final class NetworkRule {
        final Pattern pattern;
        final boolean thirdPartyOnly;
        final boolean firstPartyOnly;

        NetworkRule(Pattern pattern, boolean thirdPartyOnly, boolean firstPartyOnly) {
            this.pattern = pattern;
            this.thirdPartyOnly = thirdPartyOnly;
            this.firstPartyOnly = firstPartyOnly;
        }

        boolean matches(String url, boolean thirdParty) {
            if (thirdPartyOnly && !thirdParty) return false;
            if (firstPartyOnly && thirdParty) return false;
            return pattern.matcher(url).find();
        }
    }

    private final Set<String> blockDomains = new LinkedHashSet<>();
    private final Set<String> allowDomains = new LinkedHashSet<>();
    private final List<NetworkRule> blockRules = new ArrayList<>();
    private final List<NetworkRule> allowRules = new ArrayList<>();
    private final List<String> globalCosmetic = new ArrayList<>();
    private final Map<String, List<String>> hostCosmetic = new LinkedHashMap<>();
    private int ruleCount = 0;

    private AdBlocker() {
    }

    /** 解析规则文本；格式错误的单行规则会被忽略，不影响其余规则。 */
    public static AdBlocker parse(String text) {
        AdBlocker blocker = new AdBlocker();
        if (text == null || text.isEmpty()) return blocker;
        String[] lines = text.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) continue;
            // 不支持的指令：例外隐藏 #@#、样式注入 #$#、扩展选择器 #?# 一律跳过
            if (line.contains("#@#") || line.contains("#$#") || line.contains("#?#")) continue;
            int cosmetic = line.indexOf("##");
            if (cosmetic >= 0) {
                String domains = line.substring(0, cosmetic);
                String selector = line.substring(cosmetic + 2).trim();
                if (selector.isEmpty() || selector.startsWith("+js(") || selector.startsWith("^")) continue;
                blocker.addCosmetic(domains, selector);
                continue;
            }
            blocker.addNetworkRule(line);
        }
        return blocker;
    }

    private void addCosmetic(String domains, String selector) {
        if (domains == null || domains.trim().isEmpty()) {
            if (!globalCosmetic.contains(selector)) {
                globalCosmetic.add(selector);
                ruleCount++;
            }
            return;
        }
        boolean any = false;
        for (String part : domains.split(",")) {
            String domain = part.trim().toLowerCase(Locale.ROOT);
            if (domain.isEmpty() || domain.startsWith("~")) continue;
            List<String> list = hostCosmetic.get(domain);
            if (list == null) {
                list = new ArrayList<>();
                hostCosmetic.put(domain, list);
            }
            if (!list.contains(selector)) list.add(selector);
            any = true;
        }
        if (any) ruleCount++;
    }

    private void addNetworkRule(String line) {
        boolean exception = line.startsWith("@@");
        String body = exception ? line.substring(2) : line;
        boolean thirdPartyOnly = false;
        boolean firstPartyOnly = false;
        boolean skip = false;
        int dollar = body.lastIndexOf('$');
        if (dollar > 0) {
            String options = body.substring(dollar + 1);
            if (options.matches("[A-Za-z0-9_~=,|.*-]+")) {
                body = body.substring(0, dollar);
                for (String opt : options.split(",")) {
                    String o = opt.trim().toLowerCase(Locale.ROOT);
                    if (o.equals("third-party") || o.equals("3p")) {
                        thirdPartyOnly = true;
                    } else if (o.equals("~third-party") || o.equals("first-party") || o.equals("1p")) {
                        firstPartyOnly = true;
                    } else if (o.equals("badfilter") || o.equals("document") || o.equals("doc")
                            || o.equals("elemhide") || o.equals("generichide") || o.equals("genericblock")) {
                        skip = true;
                        break;
                    }
                }
            }
        }
        if (skip || body.isEmpty()) return;

        if (body.startsWith("||") && !thirdPartyOnly && !firstPartyOnly) {
            String rest = body.substring(2);
            if (rest.endsWith("^")) rest = rest.substring(0, rest.length() - 1);
            if (rest.matches("[a-z0-9.-]+") && rest.indexOf('.') > 0) {
                if (exception) allowDomains.add(rest);
                else blockDomains.add(rest);
                ruleCount++;
                return;
            }
        }

        Pattern pattern;
        try {
            pattern = Pattern.compile(patternToRegex(body), Pattern.CASE_INSENSITIVE);
        } catch (Exception e) {
            return;
        }
        NetworkRule rule = new NetworkRule(pattern, thirdPartyOnly, firstPartyOnly);
        if (exception) allowRules.add(rule);
        else blockRules.add(rule);
        ruleCount++;
    }

    /** 把 Adblock Plus 通配符规则转换为正则表达式。 */
    static String patternToRegex(String rule) {
        StringBuilder out = new StringBuilder();
        String s = rule;
        boolean anchorHost = false;
        if (s.startsWith("||")) {
            anchorHost = true;
            s = s.substring(2);
        } else if (s.startsWith("|")) {
            out.append('^');
            s = s.substring(1);
        }
        boolean anchorEnd = s.endsWith("|");
        if (anchorEnd) s = s.substring(0, s.length() - 1);
        if (anchorHost) out.append("^https?://(?:[a-z0-9-]+\\.)*");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '*') {
                out.append(".*");
            } else if (c == '^') {
                out.append(SEPARATOR);
            } else if ("\\.[]{}()?+$|".indexOf(c) >= 0) {
                out.append('\\').append(c);
            } else {
                out.append(c);
            }
        }
        if (anchorEnd) out.append('$');
        return out.toString();
    }

    /** 提取 URL 的小写主机名；非 http(s) 或无法解析时返回空串。 */
    static String hostOf(String url) {
        if (url == null) return "";
        int scheme = url.indexOf("://");
        if (scheme < 0) return "";
        String rest = url.substring(scheme + 3);
        int end = rest.length();
        for (int i = 0; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        String authority = rest.substring(0, end);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        if (authority.startsWith("[")) return "";
        int colon = authority.indexOf(':');
        if (colon >= 0) authority = authority.substring(0, colon);
        return authority.toLowerCase(Locale.ROOT);
    }

    private static boolean matchesHost(String host, String domain) {
        if (host.isEmpty() || domain.isEmpty()) return false;
        return host.equals(domain) || host.endsWith("." + domain);
    }

    /** 近似站点判断：取主机名最后两段比较（IP 地址直接比较完整主机名）。 */
    private static String siteOf(String host) {
        if (host.isEmpty()) return "";
        boolean ip = true;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if ((c < '0' || c > '9') && c != '.') {
                ip = false;
                break;
            }
        }
        if (ip) return host;
        String[] parts = host.split("\\.");
        if (parts.length <= 2) return host;
        return parts[parts.length - 2] + "." + parts[parts.length - 1];
    }

    static boolean isThirdParty(String host, String pageHost) {
        if (host.isEmpty() || pageHost.isEmpty()) return false;
        return !siteOf(host).equals(siteOf(pageHost));
    }

    /** 判断请求是否应被拦截（调用方需跳过主文档请求）。 */
    public boolean shouldBlock(String url, String pageUrl) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false;
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        for (String domain : allowDomains) {
            if (matchesHost(host, domain)) return false;
        }
        boolean thirdParty = isThirdParty(host, hostOf(pageUrl));
        for (NetworkRule rule : allowRules) {
            if (rule.matches(url, thirdParty)) return false;
        }
        for (String domain : blockDomains) {
            if (matchesHost(host, domain)) return true;
        }
        for (NetworkRule rule : blockRules) {
            if (rule.matches(url, thirdParty)) return true;
        }
        return false;
    }

    /** 返回当前页面适用的元素隐藏选择器（通用 + 匹配当前域名的站点规则）。 */
    public List<String> cosmeticSelectors(String pageUrl) {
        LinkedHashSet<String> result = new LinkedHashSet<>(globalCosmetic);
        String host = hostOf(pageUrl);
        if (!host.isEmpty()) {
            for (Map.Entry<String, List<String>> entry : hostCosmetic.entrySet()) {
                if (matchesHost(host, entry.getKey())) result.addAll(entry.getValue());
            }
        }
        return new ArrayList<>(result);
    }

    /** 生成注入页面的元素隐藏脚本：写入样式表 + 直接隐藏已存在节点 + MutationObserver 处理动态节点。 */
    public String cosmeticScript(String pageUrl) {
        List<String> selectors = cosmeticSelectors(pageUrl);
        if (selectors.isEmpty()) return "";
        StringBuilder css = new StringBuilder();
        StringBuilder selectorList = new StringBuilder();
        for (int i = 0; i < selectors.size(); i++) {
            String selector = selectors.get(i);
            css.append(selector).append("{display:none!important}\n");
            if (i > 0) selectorList.append(',');
            selectorList.append(selector);
        }
        return "(function(){try{if(globalThis.__mediatraceAdBlock)return;globalThis.__mediatraceAdBlock=true;"
                + "var css=" + jsonQuote(css.toString()) + ";"
                + "var s=document.createElement('style');s.id='mediatrace-adblock';s.textContent=css;"
                + "if(document.head){document.head.appendChild(s);}else{document.documentElement.appendChild(s);}"
                + "var sel=" + jsonQuote(selectorList.toString()) + ";"
                + "var hide=function(root){try{var scope=(root&&root.querySelectorAll)?root:document;"
                + "var list=scope.querySelectorAll(sel);for(var i=0;i<list.length;i++){list[i].style.setProperty('display','none','important');}}catch(e){}};"
                + "hide(document);"
                + "try{var mo=new MutationObserver(function(muts){for(var i=0;i<muts.length;i++){var added=muts[i].addedNodes;"
                + "for(var j=0;j<added.length;j++){var n=added[j];if(n.nodeType!==1)continue;"
                + "if(n.matches&&n.matches(sel)){n.style.setProperty('display','none','important');}"
                + "if(n.querySelectorAll)hide(n);}}});mo.observe(document.documentElement,{childList:true,subtree:true});}catch(e){}"
                + "}catch(e){}})();";
    }

    /** 已加载的规则数量（用于界面显示）。 */
    public int ruleCount() {
        return ruleCount;
    }

    static String jsonQuote(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"': sb.append("\\\""); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
