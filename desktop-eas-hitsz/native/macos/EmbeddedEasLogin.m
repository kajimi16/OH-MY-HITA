#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>

// A helper for the plugin's own, user-opened login window. No shared browser profile.
@interface EASLogin : NSObject <NSApplicationDelegate, NSWindowDelegate, WKNavigationDelegate, WKUIDelegate, WKHTTPCookieStoreObserver>
@property(nonatomic) BOOL proxy;
@property(nonatomic) BOOL fixture;
@property(nonatomic, strong) NSURL *entry;
@property(nonatomic, strong) WKWebsiteDataStore *store;
@property(nonatomic, strong) WKWebView *web;
@property(nonatomic, strong) NSWindow *window;
@property(nonatomic, strong) NSTextField *status;
@property(nonatomic, strong) NSURL *loadedURL;
@property(nonatomic) BOOL reading;
@property(nonatomic) BOOL pending;
@property(nonatomic) BOOL finished;
@end

@implementation EASLogin
- (NSString *)academicHost {
    if (self.fixture) return @"127.0.0.1";
    return self.proxy ? @"jw-hitsz-edu-cn.hitsz.edu.cn" : @"jw.hitsz.edu.cn";
}
- (NSSet<NSString *> *)allowedKeys {
    return self.proxy ? [NSSet setWithObject:@"SESSION"] : [NSSet setWithArray:@[@"JSESSIONID", @"route"]];
}
- (BOOL)allowedURL:(NSURL *)url {
    if (!url.host || url.user || url.password) return NO;
    NSString *host = url.host.lowercaseString;
    if (self.fixture) {
        return [url.scheme isEqualToString:@"http"] && [host isEqualToString:@"127.0.0.1"]
            && [url.port isEqual:self.entry.port];
    }
    return [url.scheme isEqualToString:@"https"] && (!url.port || url.port.integerValue == 443)
        && [@[[self academicHost], @"ids.hit.edu.cn", @"trust.hitsz.edu.cn"] containsObject:host];
}
- (BOOL)isAcademic:(NSURL *)url {
    if (![self allowedURL:url] || ![url.host.lowercaseString isEqualToString:[self academicHost]]) return NO;
    NSString *path = url.path.lowercaseString;
    for (NSString *blocked in @[@"login", @"authserver", @"/portal", @"/authentication/require", @"/trust"]) {
        if ([path containsString:blocked]) return NO;
    }
    for (NSString *prefix in @[@"/authentication/main", @"/student_index", @"/user/me", @"/xszykb", @"/xsxk"]) {
        if ([path isEqualToString:prefix] || [path hasPrefix:[prefix stringByAppendingString:@"/"]]) return YES;
    }
    return NO;
}
- (void)applicationDidFinishLaunching:(NSNotification *)notification {
    self.store = [WKWebsiteDataStore nonPersistentDataStore];
    WKWebViewConfiguration *configuration = [WKWebViewConfiguration new];
    configuration.websiteDataStore = self.store;
    self.web = [[WKWebView alloc] initWithFrame:NSZeroRect configuration:configuration];
    self.web.navigationDelegate = self;
    self.web.UIDelegate = self;
    [self.store.httpCookieStore addObserver:self];

    self.window = [[NSWindow alloc] initWithContentRect:NSMakeRect(0, 0, 920, 710)
        styleMask:NSWindowStyleMaskTitled | NSWindowStyleMaskClosable | NSWindowStyleMaskResizable
        backing:NSBackingStoreBuffered defer:NO];
    self.window.title = @"深圳教务 · 内嵌登录";
    self.window.delegate = self;
    self.window.releasedWhenClosed = NO;
    self.status = [NSTextField labelWithString:@"独立登录窗，只同步本次教务会话。"];
    NSButton *cancel = [NSButton buttonWithTitle:@"取消" target:self action:@selector(cancelLogin:)];
    NSStackView *bar = [NSStackView stackViewWithViews:@[self.status, [NSView new], cancel]];
    bar.orientation = NSUserInterfaceLayoutOrientationHorizontal;
    bar.spacing = 12;
    NSView *view = [NSView new];
    bar.translatesAutoresizingMaskIntoConstraints = NO;
    self.web.translatesAutoresizingMaskIntoConstraints = NO;
    [view addSubview:bar];
    [view addSubview:self.web];
    [NSLayoutConstraint activateConstraints:@[
        [bar.topAnchor constraintEqualToAnchor:view.topAnchor constant:10],
        [bar.leadingAnchor constraintEqualToAnchor:view.leadingAnchor constant:12],
        [bar.trailingAnchor constraintEqualToAnchor:view.trailingAnchor constant:-12],
        [self.web.topAnchor constraintEqualToAnchor:bar.bottomAnchor constant:10],
        [self.web.leadingAnchor constraintEqualToAnchor:view.leadingAnchor],
        [self.web.trailingAnchor constraintEqualToAnchor:view.trailingAnchor],
        [self.web.bottomAnchor constraintEqualToAnchor:view.bottomAnchor]
    ]];
    self.window.contentView = view;
    [self.window center];
    [self.window makeKeyAndOrderFront:nil];
    [NSApp activateIgnoringOtherApps:YES];
    [self.web loadRequest:[NSURLRequest requestWithURL:self.entry]];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 420 * NSEC_PER_SEC), dispatch_get_main_queue(), ^{
        [self finish:3 handoff:nil];
    });
}
- (void)webView:(WKWebView *)webView decidePolicyForNavigationAction:(WKNavigationAction *)action
    decisionHandler:(void (^)(WKNavigationActionPolicy))handler {
    NSURL *url = action.request.URL;
    if ([self allowedURL:url]) {
        if (!action.targetFrame || action.targetFrame.isMainFrame) self.status.stringValue = url.host;
        handler(WKNavigationActionPolicyAllow);
    } else {
        self.status.stringValue = @"不支持此跳转，请使用系统浏览器。";
        handler(WKNavigationActionPolicyCancel);
    }
}
- (WKWebView *)webView:(WKWebView *)webView createWebViewWithConfiguration:(WKWebViewConfiguration *)configuration
    forNavigationAction:(WKNavigationAction *)action windowFeatures:(WKWindowFeatures *)features {
    if (!action.targetFrame && [self allowedURL:action.request.URL]) [webView loadRequest:action.request];
    return nil;
}
- (void)webView:(WKWebView *)webView didStartProvisionalNavigation:(WKNavigation *)navigation {
    self.loadedURL = nil;
}
- (void)webView:(WKWebView *)webView didFinishNavigation:(WKNavigation *)navigation {
    self.loadedURL = webView.URL;
    [self inspectSession];
}
- (void)webView:(WKWebView *)webView didFailProvisionalNavigation:(WKNavigation *)navigation
    withError:(NSError *)error {
    if (error.code != NSURLErrorCancelled) self.status.stringValue = @"页面无法加载，请改用系统浏览器。";
}
- (void)cookiesDidChangeInCookieStore:(WKHTTPCookieStore *)cookieStore {
    [self inspectSession];
}
- (void)inspectSession {
    NSURL *url = self.loadedURL;
    if (self.finished || !url || ![url isEqual:self.web.URL] || ![self isAcademic:url]) return;
    if (self.reading) { self.pending = YES; return; }
    self.reading = YES;
    [self.store.httpCookieStore getAllCookies:^(NSArray<NSHTTPCookie *> *cookies) {
        self.reading = NO;
        BOOL needCheck = self.pending;
        self.pending = NO;
        if (!self.finished && [self.loadedURL isEqual:url] && [self.web.URL isEqual:url]) {
            NSMutableDictionary<NSString *, NSString *> *match = [NSMutableDictionary new];
            NSSet *allowed = [self allowedKeys];
            for (NSHTTPCookie *cookie in cookies) {
                NSString *domain = [cookie.domain.lowercaseString
                    stringByTrimmingCharactersInSet:[NSCharacterSet characterSetWithCharactersInString:@"."]];
                if (![domain isEqualToString:[self academicHost]] || ![cookie.path isEqualToString:@"/"]
                    || (!self.fixture && !cookie.isSecure) || ![allowed containsObject:cookie.name]
                    || cookie.value.length == 0 || [cookie.value lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 4096
                    || (cookie.expiresDate && [cookie.expiresDate timeIntervalSinceNow] <= 0)) continue;
                // Multiple viable values for a session key are ambiguous; do not forward either.
                if (match[cookie.name]) return;
                match[cookie.name] = cookie.value;
            }
            if (match.count == allowed.count) {
                NSData *data = [NSJSONSerialization dataWithJSONObject:match options:0 error:nil];
                if (!data || data.length > 16384) { [self finish:3 handoff:nil]; return; }
                [self finish:0 handoff:data];
                return;
            }
        }
        if (needCheck) [self inspectSession];
    }];
}
- (void)windowWillClose:(NSNotification *)notification { [self finish:2 handoff:nil]; }
- (void)cancelLogin:(id)sender { [self finish:2 handoff:nil]; }
- (void)finish:(int)code handoff:(NSData *)data {
    if (self.finished) return;
    self.finished = YES;
    [self.store.httpCookieStore removeObserver:self];
    [self.web stopLoading];
    if (data) [NSFileHandle.fileHandleWithStandardOutput writeData:data];
    exit(code);
}
@end

int main(int argc, const char **argv) {
    @autoreleasepool {
        if (argc < 2) return 3;
        NSString *mode = [NSString stringWithUTF8String:argv[1]];
        if (![@[@"DIRECT", @"PROXY"] containsObject:mode]) return 3;
        EASLogin *login = [EASLogin new];
        login.proxy = [mode isEqualToString:@"PROXY"];
        login.entry = [NSURL URLWithString:login.proxy
            ? @"https://jw-hitsz-edu-cn.hitsz.edu.cn/authentication/main"
            : @"https://ids.hit.edu.cn/authserver/login?service=https%3A%2F%2Fjw.hitsz.edu.cn%2FcasLogin"];
#ifdef HITA_EAS_FIXTURE
        if (argc == 3) {
            NSURL *target = [NSURL URLWithString:[NSString stringWithUTF8String:argv[2]]];
            if (![target.scheme isEqualToString:@"http"] || ![target.host isEqualToString:@"127.0.0.1"]
                || !target.port || target.user || target.password) return 3;
            login.fixture = YES;
            login.entry = target;
        }
#else
        if (argc != 2) return 3;
#endif
        NSApplication *app = [NSApplication sharedApplication];
        [app setActivationPolicy:NSApplicationActivationPolicyRegular];
        app.delegate = login;
        [app run];
    }
    return 3;
}
