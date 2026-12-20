/**
 * 轻量广告拦截引擎（ArkTS），实现 AdGuard / Adblock Plus 规则的常用子集：
 * 域名拦截（||domain^）、例外放行（@@||domain^）、通配符模式（* ^ |）、$third-party 等少量选项、
 * 通用与域名限定的元素隐藏（##selector / example.com##selector）。
 * 与安卓端 AdBlocker.java 行为保持一致。
 */
const RE_DOMAIN: RegExp = /^[a-z0-9.-]+$/;
const RE_OPTIONS: RegExp = /^[A-Za-z0-9_~=,|.*-]+$/;
const SEPARATOR: string = '(?:[^a-z0-9_.%-]|$)';
const SPECIAL_CHARS: string = '\\.[]{}()?+$|';

class NetworkRule {
  pattern: RegExp;
  thirdPartyOnly: boolean;
  firstPartyOnly: boolean;

  constructor(pattern: RegExp, thirdPartyOnly: boolean, firstPartyOnly: boolean) {
    this.pattern = pattern;
    this.thirdPartyOnly = thirdPartyOnly;
    this.firstPartyOnly = firstPartyOnly;
  }

  matches(url: string, thirdParty: boolean): boolean {
    if (this.thirdPartyOnly && !thirdParty) return false;
    if (this.firstPartyOnly && thirdParty) return false;
    return this.pattern.test(url);
  }
}

export class AdBlocker {
  private blockDomains: string[] = [];
  private allowDomains: string[] = [];
  private blockRules: NetworkRule[] = [];
  private allowRules: NetworkRule[] = [];
  private globalCosmetic: string[] = [];
  private hostCosmetic: Map<string, string[]> = new Map<string, string[]>();
  private ruleCountValue: number = 0;

  /** 解析规则文本；格式错误的单行规则会被忽略，不影响其余规则。 */
  static parse(text: string): AdBlocker {
    const blocker = new AdBlocker();
    if (text.length === 0) return blocker;
    const lines: string[] = text.split(/\r?\n/);
    for (const raw of lines) {
      const line: string = raw.trim();
      if (line.length === 0 || line.startsWith('!') || line.startsWith('[')) continue;
      // 不支持的指令：例外隐藏 #@#、样式注入 #$#、扩展选择器 #?# 一律跳过
      if (line.includes('#@#') || line.includes('#$#') || line.includes('#?#')) continue;
      const cosmetic: number = line.indexOf('##');
      if (cosmetic >= 0) {
        const domains: string = line.substring(0, cosmetic);
        const selector: string = line.substring(cosmetic + 2).trim();
        if (selector.length === 0 || selector.startsWith('+js(') || selector.startsWith('^')) continue;
        blocker.addCosmetic(domains, selector);
        continue;
      }
      blocker.addNetworkRule(line);
    }
    return blocker;
  }

  private addCosmetic(domains: string, selector: string): void {
    if (domains.trim().length === 0) {
      if (this.globalCosmetic.indexOf(selector) < 0) {
        this.globalCosmetic.push(selector);
        this.ruleCountValue++;
      }
      return;
    }
    let any: boolean = false;
    for (const part of domains.split(',')) {
      const domain: string = part.trim().toLowerCase();
      if (domain.length === 0 || domain.startsWith('~')) continue;
      let list: string[] | undefined = this.hostCosmetic.get(domain);
      if (list === undefined) {
        list = [];
        this.hostCosmetic.set(domain, list);
      }
      if (list.indexOf(selector) < 0) list.push(selector);
      any = true;
    }
    if (any) this.ruleCountValue++;
  }

  private addNetworkRule(line: string): void {
    const exception: boolean = line.startsWith('@@');
    let body: string = exception ? line.substring(2) : line;
    let thirdPartyOnly: boolean = false;
    let firstPartyOnly: boolean = false;
    let skip: boolean = false;
    const dollar: number = body.lastIndexOf('$');
    if (dollar > 0) {
      const options: string = body.substring(dollar + 1);
      if (RE_OPTIONS.test(options)) {
        body = body.substring(0, dollar);
        for (const opt of options.split(',')) {
          const o: string = opt.trim().toLowerCase();
          if (o === 'third-party' || o === '3p') {
            thirdPartyOnly = true;
          } else if (o === '~third-party' || o === 'first-party' || o === '1p') {
            firstPartyOnly = true;
          } else if (o === 'badfilter' || o === 'document' || o === 'doc'
            || o === 'elemhide' || o === 'generichide' || o === 'genericblock') {
            skip = true;
            break;
          }
        }
      }
    }
    if (skip || body.length === 0) return;

    if (body.startsWith('||') && !thirdPartyOnly && !firstPartyOnly) {
      let rest: string = body.substring(2);
      if (rest.endsWith('^')) rest = rest.substring(0, rest.length - 1);
      if (RE_DOMAIN.test(rest) && rest.indexOf('.') > 0) {
        if (exception) {
          if (this.allowDomains.indexOf(rest) < 0) this.allowDomains.push(rest);
        } else if (this.blockDomains.indexOf(rest) < 0) {
          this.blockDomains.push(rest);
        }
        this.ruleCountValue++;
        return;
      }
    }

    let pattern: RegExp;
    try {
      pattern = new RegExp(AdBlocker.patternToRegex(body), 'i');
    } catch (e) {
      return;
    }
    const rule = new NetworkRule(pattern, thirdPartyOnly, firstPartyOnly);
    if (exception) this.allowRules.push(rule);
    else this.blockRules.push(rule);
    this.ruleCountValue++;
  }

  /** 把 Adblock Plus 通配符规则转换为正则表达式。 */
  static patternToRegex(rule: string): string {
    let out: string = '';
    let s: string = rule;
    let anchorHost: boolean = false;
    if (s.startsWith('||')) {
      anchorHost = true;
      s = s.substring(2);
    } else if (s.startsWith('|')) {
      out += '^';
      s = s.substring(1);
    }
    const anchorEnd: boolean = s.endsWith('|');
    if (anchorEnd) s = s.substring(0, s.length - 1);
    if (anchorHost) out += '^https?://(?:[a-z0-9-]+\\.)*';
    for (let i = 0; i < s.length; i++) {
      const c: string = s.charAt(i);
      if (c === '*') {
        out += '.*';
      } else if (c === '^') {
        out += SEPARATOR;
      } else if (SPECIAL_CHARS.indexOf(c) >= 0) {
        out += '\\' + c;
      } else {
        out += c;
      }
    }
    if (anchorEnd) out += '$';
    return out;
  }

  /** 提取 URL 的小写主机名；非 http(s) 或无法解析时返回空串。 */
  static hostOf(url: string): string {
    if (url.length === 0) return '';
    const scheme: number = url.indexOf('://');
    if (scheme < 0) return '';
    const rest: string = url.substring(scheme + 3);
    let end: number = rest.length;
    for (let i = 0; i < rest.length; i++) {
      const c: string = rest.charAt(i);
      if (c === '/' || c === '?' || c === '#') {
        end = i;
        break;
      }
    }
    let authority: string = rest.substring(0, end);
    const at: number = authority.lastIndexOf('@');
    if (at >= 0) authority = authority.substring(at + 1);
    if (authority.startsWith('[')) return '';
    const colon: number = authority.indexOf(':');
    if (colon >= 0) authority = authority.substring(0, colon);
    return authority.toLowerCase();
  }

  private static matchesHost(host: string, domain: string): boolean {
    if (host.length === 0 || domain.length === 0) return false;
    return host === domain || host.endsWith('.' + domain);
  }

  /** 近似站点判断：取主机名最后两段比较（IP 地址直接比较完整主机名）。 */
  private static siteOf(host: string): string {
    if (host.length === 0) return '';
    let ip: boolean = true;
    for (let i = 0; i < host.length; i++) {
      const c: string = host.charAt(i);
      if ((c < '0' || c > '9') && c !== '.') {
        ip = false;
        break;
      }
    }
    if (ip) return host;
    const parts: string[] = host.split('.');
    if (parts.length <= 2) return host;
    return parts[parts.length - 2] + '.' + parts[parts.length - 1];
  }

  static isThirdParty(host: string, pageHost: string): boolean {
    if (host.length === 0 || pageHost.length === 0) return false;
    return AdBlocker.siteOf(host) !== AdBlocker.siteOf(pageHost);
  }

  /** 判断请求是否应被拦截（调用方需跳过主文档请求）。 */
  shouldBlock(url: string, pageUrl: string): boolean {
    if (url.length === 0) return false;
    const lower: string = url.toLowerCase();
    if (!lower.startsWith('http://') && !lower.startsWith('https://')) return false;
    const host: string = AdBlocker.hostOf(url);
    if (host.length === 0) return false;
    for (const domain of this.allowDomains) {
      if (AdBlocker.matchesHost(host, domain)) return false;
    }
    const thirdParty: boolean = AdBlocker.isThirdParty(host, AdBlocker.hostOf(pageUrl));
    for (const rule of this.allowRules) {
      if (rule.matches(url, thirdParty)) return false;
    }
    for (const domain of this.blockDomains) {
      if (AdBlocker.matchesHost(host, domain)) return true;
    }
    for (const rule of this.blockRules) {
      if (rule.matches(url, thirdParty)) return true;
    }
    return false;
  }

  /** 返回当前页面适用的元素隐藏选择器（通用 + 匹配当前域名的站点规则）。 */
  cosmeticSelectors(pageUrl: string): string[] {
    const result: string[] = [];
    for (const selector of this.globalCosmetic) result.push(selector);
    const host: string = AdBlocker.hostOf(pageUrl);
    if (host.length > 0) {
      this.hostCosmetic.forEach((value: string[], key: string) => {
        if (!AdBlocker.matchesHost(host, key)) return;
        for (const selector of value) {
          if (result.indexOf(selector) < 0) result.push(selector);
        }
      });
    }
    return result;
  }

  /** 生成注入页面的元素隐藏脚本：写入样式表 + 直接隐藏已存在节点 + MutationObserver 处理动态节点。 */
  cosmeticScript(pageUrl: string): string {
    const selectors: string[] = this.cosmeticSelectors(pageUrl);
    if (selectors.length === 0) return '';
    let css: string = '';
    let selectorList: string = '';
    for (let i = 0; i < selectors.length; i++) {
      const selector: string = selectors[i];
      css += selector + '{display:none!important}\n';
      if (i > 0) selectorList += ',';
      selectorList += selector;
    }
    const cssJson: string = JSON.stringify(css);
    const selJson: string = JSON.stringify(selectorList);
    return '(function(){try{if(globalThis.__mediatraceAdBlock)return;globalThis.__mediatraceAdBlock=true;'
      + 'var css=' + cssJson + ';'
      + 'var s=document.createElement(\'style\');s.id=\'mediatrace-adblock\';s.textContent=css;'
      + 'if(document.head){document.head.appendChild(s);}else{document.documentElement.appendChild(s);}'
      + 'var sel=' + selJson + ';'
      + 'var hide=function(root){try{var scope=(root&&root.querySelectorAll)?root:document;'
      + 'var list=scope.querySelectorAll(sel);for(var i=0;i<list.length;i++){list[i].style.setProperty(\'display\',\'none\',\'important\');}}catch(e){}};'
      + 'hide(document);'
      + 'try{var mo=new MutationObserver(function(muts){for(var i=0;i<muts.length;i++){var added=muts[i].addedNodes;'
      + 'for(var j=0;j<added.length;j++){var n=added[j];if(n.nodeType!==1)continue;'
      + 'if(n.matches&&n.matches(sel)){n.style.setProperty(\'display\',\'none\',\'important\');}'
      + 'if(n.querySelectorAll)hide(n);}}});mo.observe(document.documentElement,{childList:true,subtree:true});}catch(e){}'
      + '}catch(e){}})();';
  }

  /** 已加载的规则数量（用于界面显示）。 */
  ruleCount(): number {
    return this.ruleCountValue;
  }
}
