package mosslib.api;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * MossLib 声明式 GUI：一个类装多个 GUI，按 id 切页 / 定位按钮 / 换布局。
 * 有贴图（九宫格 / 整图）和无贴图（纯 fill 面板）都支持。
 *
 * 用法：
 *   import mosslib.api.Gui;
 *   import mosslib.api.Gui.Book;
 *   public class MyScreen extends Gui.PagedScreen {
 *       protected void define(Book book) {
 *           book.page("main", 440, 260)
 *               .skin(Gui.vector(Gui.VectorSpec.TARDIS))
 *               .layout("default", l -> l.put("apply", 16, 224, 200, 20))
 *               .button("apply", ..., this::apply);
 *       }
 *   }
 */
public final class Gui {
    private Gui() {}

    // ================= 皮肤工厂 =================

    /** 无贴图：纯 fill 面板（阴影/背景/边框/内发光/标题栏）。 */
    public static Skin vector(VectorSpec spec) { return new VectorSkin(spec); }

    /** 九宫格贴图：border 是四条边的像素厚度，texW/texH 是贴图自身像素尺寸。 */
    public static Skin nineSlice(Identifier tex, int border, int texW, int texH) {
        return new NineSliceSkin(tex, border, border, border, border, texW, texH);
    }

    /** 四边厚度不同的九宫格。 */
    public static Skin nineSlice(Identifier tex, int left, int top, int right, int bottom,
                                 int texW, int texH) {
        return new NineSliceSkin(tex, left, top, right, bottom, texW, texH);
    }

    /** 整张贴图铺满面板（按面板尺寸拉伸）。 */
    public static Skin fullTexture(Identifier tex) { return new FullTextureSkin(tex); }

    /** 什么都不画：纯控件浮在世界之上。 */
    public static Skin none() { return NoSkin.INSTANCE; }

    // ================= 基础类型 =================

    /** 面板内矩形。布局坐标相对面板左上角，所以同一套布局在任何窗口尺寸下都能用。 */
    public static final class Rect {
        public final int x, y, w, h;

        public Rect(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        public int left() { return x; }
        public int top() { return y; }
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public int centerX() { return x + w / 2; }
        public int centerY() { return y + h / 2; }

        @Override
        public String toString() { return "Rect[" + x + "," + y + " " + w + "x" + h + "]"; }
    }

    /** 对 GuiGraphicsExtractor 的薄封装：Mojang 改 GUI API 时只改这一个嵌套类。 */
    public static final class Painter {
        private final GuiGraphicsExtractor ctx;
        private final Font font;

        public Painter(GuiGraphicsExtractor ctx, Font font) {
            this.ctx = ctx;
            this.font = font;
        }

        public GuiGraphicsExtractor raw() { return ctx; }
        public Font font() { return font; }

        public void fill(int x0, int y0, int x1, int y1, int color) {
            ctx.fill(x0, y0, x1, y1, color);
        }

        /** 注意：26.3 的 blit 参数顺序是 (u0, u1, v0, v1)。 */
        public void blit(Identifier tex, int x0, int y0, int x1, int y1,
                         float u0, float u1, float v0, float v1) {
            ctx.blit(tex, x0, y0, x1, y1, u0, u1, v0, v1);
        }

        public void text(Component c, int x, int y, int color) {
            ctx.text(font, c, x, y, color);
        }

        public void centeredText(Component c, int x, int y, int color) {
            ctx.centeredText(font, c, x, y, color);
        }

        /** 把整张贴图铺进矩形（UV 0..1）。 */
        public void blitFull(Identifier tex, int x, int y, int w, int h) {
            blit(tex, x, y, x + w, y + h, 0.0f, 1.0f, 0.0f, 1.0f);
        }
    }

    /** 自定义绘制回调。 */
    @FunctionalInterface
    public interface DrawCallback {
        void draw(Painter g, Rect rect, float partialTick);
    }

    /** 面板皮肤：决定面板长什么样。坐标是屏幕绝对坐标。 */
    public interface Skin {
        void paint(Painter g, int x, int y, int w, int h, Component title);

        /** 标题栏高度，0 = 没有标题栏。 */
        int headerHeight();
    }

    /** 库与 Screen 之间的最小接口，实现见 PagedScreen。 */
    public interface Host {
        Font font();
        int width();
        int height();
        void addButton(Button button);
        void addEdit(EditBox edit);
        /** 结构变了（切页/切布局/显隐），需要重新 init。 */
        void requestRebuild();
    }

    // ================= 无贴图面板参数 =================

    /** 无贴图面板的参数，颜色全是 ARGB。 */
    public static final class VectorSpec {
        public final int bg, border, glow, accent, headerBg, divider;
        public final int shadowLayers;
        public final int headerHeight;
        public final boolean decoratedTitle;

        private VectorSpec(Builder b) {
            this.bg = b.bg;
            this.border = b.border;
            this.glow = b.glow;
            this.accent = b.accent;
            this.headerBg = b.headerBg;
            this.divider = b.divider;
            this.shadowLayers = b.shadowLayers;
            this.headerHeight = b.headerHeight;
            this.decoratedTitle = b.decoratedTitle;
        }

        public static Builder builder() { return new Builder(); }

        /** TARDIS 风格：紫边 + 内发光 + ✦ 标题。与 doctor_m 现有面板逐像素一致。 */
        public static final VectorSpec TARDIS = builder()
                .bg(0xF0000000).border(0xFFB088FF).glow(0x50B088FF)
                .accent(0xFFD0A8FF).headerBg(0x60000000).divider(0x30FFFFFF)
                .shadowLayers(3).headerHeight(26).decoratedTitle(true)
                .build();

        public MutableComponent decorate(Component title) {
            if (!decoratedTitle) return title.copy();
            return Component.literal("✦ ").withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(title.copy().withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" ✦").withStyle(ChatFormatting.LIGHT_PURPLE));
        }

        public static final class Builder {
            private int bg = 0xF0000000;
            private int border = 0xFFFFFFFF;
            private int glow = 0x50FFFFFF;
            private int accent = 0xFFFFFFFF;
            private int headerBg = 0x60000000;
            private int divider = 0x30FFFFFF;
            private int shadowLayers = 3;
            private int headerHeight = 26;
            private boolean decoratedTitle = true;

            public Builder bg(int v) { this.bg = v; return this; }
            public Builder border(int v) { this.border = v; return this; }
            public Builder glow(int v) { this.glow = v; return this; }
            public Builder accent(int v) { this.accent = v; return this; }
            public Builder headerBg(int v) { this.headerBg = v; return this; }
            public Builder divider(int v) { this.divider = v; return this; }
            public Builder shadowLayers(int v) { this.shadowLayers = v; return this; }
            public Builder headerHeight(int v) { this.headerHeight = v; return this; }
            public Builder decoratedTitle(boolean v) { this.decoratedTitle = v; return this; }

            public VectorSpec build() { return new VectorSpec(this); }
        }
    }

    // ================= 布局 =================

    /** 一套布局：id → 面板内矩形。切布局只是换表，控件状态保留。 */
    public static final class Layout {
        private final String id;
        private final Map<String, Rect> rects = new LinkedHashMap<>();

        public Layout(String id) { this.id = id; }

        public String id() { return id; }

        public Layout put(String elementId, int x, int y, int w, int h) {
            rects.put(elementId, new Rect(x, y, w, h));
            return this;
        }

        public Layout put(String elementId, Rect rect) {
            rects.put(elementId, rect);
            return this;
        }

        public Layout remove(String elementId) {
            rects.remove(elementId);
            return this;
        }

        public boolean has(String elementId) { return rects.containsKey(elementId); }
        public Rect get(String elementId) { return rects.get(elementId); }
        public Map<String, Rect> all() { return Collections.unmodifiableMap(rects); }
        public List<String> ids() { return new ArrayList<>(rects.keySet()); }
    }

    // ================= 元素句柄 =================

    /** 元素句柄：按 id 拿到，用来改位置/文字/显隐/启用。 */
    public static final class Element {
        final String id;
        final Page page;
        AbstractWidget widget;   // 主控件
        AbstractWidget widget2;  // cycle 的第二个按钮
        boolean hidden;
        boolean enabled = true;

        Element(Page page, String id) {
            this.page = page;
            this.id = id;
        }

        public String id() { return id; }
        public boolean isHidden() { return hidden; }
        public boolean isEnabled() { return enabled; }

        /** 挪位置：写进当前布局并重建（状态保留，EditBox 打的字不丢）。 */
        public Element moveTo(int x, int y, int w, int h) {
            page.currentLayout().put(id, x, y, w, h);
            page.requestRebuild();
            return this;
        }

        public Element hide() {
            hidden = true;
            page.requestRebuild();
            return this;
        }

        public Element show() {
            hidden = false;
            page.requestRebuild();
            return this;
        }

        /** 换文字：Button 改标题，EditBox 改内容，Label 改文案。 */
        public Element setText(Component text) {
            page.setItemText(id, text);
            if (widget instanceof Button b) b.setMessage(text);
            else if (widget instanceof EditBox box) box.setValue(text.getString());
            return this;
        }

        public String text() { return page.itemText(id); }

        public Element setValue(String value) {
            page.setItemValue(id, value);
            if (widget instanceof EditBox box) box.setValue(value);
            return this;
        }

        public String value() {
            if (widget instanceof EditBox box) return box.getValue();
            return page.itemValue(id);
        }

        public Element setEnabled(boolean value) {
            this.enabled = value;
            if (widget != null) widget.active = value;
            if (widget2 != null) widget2.active = value;
            return this;
        }

        public AbstractWidget widget() { return widget; }
        public AbstractWidget widget2() { return widget2; }
    }

    // ================= 页面 =================

    /**
     * 一个 GUI 页面：面板尺寸 + 皮肤 + 元素 + 布局。
     * 元素靠 id 在布局里找位置；布局里没有的 id 不显示。
     */
    public static final class Page {
        public static final String DEFAULT_LAYOUT = "default";

        final String id;
        final Book book;
        final int panelW, panelH;

        private final Map<String, Layout> layouts = new LinkedHashMap<>();
        private String layoutId = DEFAULT_LAYOUT;

        private Skin skin = none();
        private Component title;
        private boolean hideTitle;

        private final List<Item> items = new ArrayList<>();
        private final Map<String, Item> itemById = new LinkedHashMap<>();
        private final Map<String, Element> elements = new LinkedHashMap<>();

        private Font font;
        private Rect panel;
        private boolean initializing;

        Page(String id, Book book, int panelW, int panelH) {
            this.id = id;
            this.book = book;
            this.panelW = panelW;
            this.panelH = panelH;
        }

        // ===== 外观 =====
        public Page skin(Skin skin) { this.skin = skin; return this; }

        public Page title(Component title) {
            this.title = title;
            this.hideTitle = false;
            return this;
        }

        public Page hideTitle() {
            this.title = null;
            this.hideTitle = true;
            return this;
        }

        public Component title() {
            if (hideTitle) return null;
            return title != null ? title : book.defaultTitle();
        }

        public int panelWidth() { return panelW; }
        public int panelHeight() { return panelH; }
        public int headerHeight() { return skin.headerHeight(); }

        // ===== 布局 =====
        public Page layout(String layoutId, Consumer<Layout> definition) {
            Layout l = layouts.computeIfAbsent(layoutId, k -> new Layout(k));
            definition.accept(l);
            if (DEFAULT_LAYOUT.equals(this.layoutId) && !layouts.containsKey(DEFAULT_LAYOUT)) {
                this.layoutId = layoutId;   // 第一个声明的布局自动成为当前布局
            }
            requestRebuild();
            return this;
        }

        public Page useLayout(String layoutId) {
            if (!layouts.containsKey(layoutId)) {
                throw new IllegalArgumentException("[" + id + "] no layout: " + layoutId);
            }
            if (layoutId.equals(this.layoutId)) return this;
            this.layoutId = layoutId;
            requestRebuild();
            return this;
        }

        public String layoutId() { return layoutId; }

        /** 快捷：往当前布局放一个矩形。 */
        public Page at(String elementId, int x, int y, int w, int h) {
            currentLayout().put(elementId, x, y, w, h);
            requestRebuild();
            return this;
        }

        Layout currentLayout() { return layouts.computeIfAbsent(layoutId, k -> new Layout(k)); }

        private Rect currentRect(String elementId) {
            Layout l = layouts.get(layoutId);
            return l == null ? null : l.get(elementId);
        }

        // ===== 元素声明 =====
        public Page button(String elementId, Component text, Runnable onClick) {
            return add(new ButtonItem(elementId, text, onClick));
        }

        /** 一对 < > 循环按钮，各占 rect 一半，中间 4px 缝。 */
        public Page cycle(String elementId, IntConsumer dir) {
            return add(new CycleItem(elementId, dir));
        }

        public Page edit(String elementId, String initial) {
            return add(new EditItem(elementId, initial, 32767, null));
        }

        public Page edit(String elementId, String initial, int maxLength) {
            return add(new EditItem(elementId, initial, maxLength, null));
        }

        public Page label(String elementId, Component text) {
            return add(new LabelItem(elementId, text, 0xFFFFFFFF, false));
        }

        public Page label(String elementId, Component text, int color) {
            return add(new LabelItem(elementId, text, color, false));
        }

        public Page centeredLabel(String elementId, Component text, int color) {
            return add(new LabelItem(elementId, text, color, true));
        }

        /** 1px 横线，只用到 rect 的 x 和 w。 */
        public Page divider(String elementId, int color) {
            return add(new DividerItem(elementId, color));
        }

        /** 自定义绘制区，每帧调用。回调里调 hide()/useLayout()/show() 不会炸，重建会攒到本轮渲染结束。 */
        public Page draw(String elementId, DrawCallback callback) {
            return add(new DrawItem(elementId, callback));
        }

        /** 贴图区：资源存在就 blit，不存在画提示文字。 */
        public Page image(String elementId, Identifier texture, Component missingText) {
            return add(new ImageItem(elementId, texture, missingText));
        }

        private Page add(Item item) {
            if (itemById.put(item.id, item) != null) {
                throw new IllegalArgumentException("[" + id + "] duplicate element id: " + item.id);
            }
            items.add(item);
            return this;
        }

        // ===== 句柄 =====
        public Element element(String elementId) {
            Element e = elements.get(elementId);
            if (e == null) {
                if (!itemById.containsKey(elementId)) {
                    throw new IllegalArgumentException("[" + id + "] no element: " + elementId);
                }
                e = new Element(this, elementId);
                elements.put(elementId, e);
            }
            return e;
        }

        public boolean hasElement(String elementId) { return itemById.containsKey(elementId); }

        // ===== 内部：状态读写 =====
        void requestRebuild() {
            if (initializing) return;
            book.requestRebuild();
        }

        void setItemText(String elementId, Component text) {
            Item it = itemById.get(elementId);
            if (it instanceof ButtonItem b) b.text = text;
            else if (it instanceof LabelItem l) l.text = text;
        }

        String itemText(String elementId) {
            Item it = itemById.get(elementId);
            if (it instanceof ButtonItem b) return b.text.getString();
            if (it instanceof LabelItem l) return l.text.getString();
            if (it instanceof EditItem e) return e.value;
            return "";
        }

        void setItemValue(String elementId, String value) {
            Item it = itemById.get(elementId);
            if (it instanceof EditItem e) e.value = value;
        }

        String itemValue(String elementId) {
            Item it = itemById.get(elementId);
            return it instanceof EditItem e ? e.value : "";
        }

        // ===== 内部：生命周期 =====
        void init(Font font, Host host) {
            this.font = font;
            this.panel = new Rect((host.width() - panelW) / 2, (host.height() - panelH) / 2, panelW, panelH);
            this.initializing = true;
            try {
                captureState();
                for (Element e : elements.values()) {
                    e.widget = null;
                    e.widget2 = null;
                }
                for (Item item : items) {
                    Rect r = currentRect(item.id);
                    if (r == null) continue;
                    Element e = element(item.id);
                    if (e.hidden) continue;
                    item.mount(host, font, e, panel.x + r.x, panel.y + r.y, r.w, r.h);
                }
            } finally {
                this.initializing = false;
            }
        }

        /** 重建前把控件里的实时状态抄回声明，EditBox 打的字就不会丢。 */
        private void captureState() {
            for (Item item : items) {
                Element e = elements.get(item.id);
                if (e == null) continue;
                if (item instanceof EditItem ei && e.widget instanceof EditBox box) {
                    ei.value = box.getValue();
                } else if (item instanceof ButtonItem bi && e.widget instanceof Button b) {
                    bi.text = b.getMessage();
                }
            }
        }

        void clearWidgets() {
            for (Element e : elements.values()) {
                e.widget = null;
                e.widget2 = null;
            }
        }

        void render(Painter g, float partialTick) {
            if (panel == null) return;
            skin.paint(g, panel.x, panel.y, panel.w, panel.h, title());
            for (Item item : items) {
                Element e = elements.get(item.id);
                if (e != null && e.hidden) continue;
                Rect r = currentRect(item.id);
                if (r == null) continue;
                item.paint(g, panel.x + r.x, panel.y + r.y, r.w, r.h, partialTick);
            }
        }

        // ================= 元素实现（包内可见） =================

        private abstract static class Item {
            final String id;
            Item(String id) { this.id = id; }
            void mount(Host host, Font font, Element e, int x, int y, int w, int h) {}
            void paint(Painter g, int x, int y, int w, int h, float partialTick) {}
        }

        private static final class ButtonItem extends Item {
            Component text;
            final Runnable onClick;
            ButtonItem(String id, Component text, Runnable onClick) {
                super(id);
                this.text = text;
                this.onClick = onClick;
            }
            @Override
            void mount(Host host, Font font, Element e, int x, int y, int w, int h) {
                Button b = Button.builder(text, btn -> onClick.run())
                        .pos(x, y).size(w, h).build();
                b.active = e.enabled;
                e.widget = b;
                host.addButton(b);
            }
        }

        private static final class CycleItem extends Item {
            final IntConsumer dir;
            CycleItem(String id, IntConsumer dir) { super(id); this.dir = dir; }
            @Override
            void mount(Host host, Font font, Element e, int x, int y, int w, int h) {
                int gap = 4;
                int bw = (w - gap) / 2;
                Button left = Button.builder(Component.literal("<"), b -> dir.accept(-1))
                        .pos(x, y).size(bw, h).build();
                Button right = Button.builder(Component.literal(">"), b -> dir.accept(1))
                        .pos(x + bw + gap, y).size(bw, h).build();
                left.active = e.enabled;
                right.active = e.enabled;
                e.widget = left;
                e.widget2 = right;
                host.addButton(left);
                host.addButton(right);
            }
        }

        private static final class EditItem extends Item {
            String value;
            final int maxLength;
            final Component hint;
            EditItem(String id, String value, int maxLength, Component hint) {
                super(id);
                this.value = value;
                this.maxLength = maxLength;
                this.hint = hint;
            }
            @Override
            void mount(Host host, Font font, Element e, int x, int y, int w, int h) {
                EditBox box = new EditBox(font, x, y, w, h,
                        hint != null ? hint : Component.literal(id));
                box.setMaxLength(maxLength);
                box.setValue(value);
                box.active = e.enabled;
                e.widget = box;
                host.addEdit(box);
            }
        }

        private static final class LabelItem extends Item {
            Component text;
            final int color;
            final boolean centered;
            LabelItem(String id, Component text, int color, boolean centered) {
                super(id);
                this.text = text;
                this.color = color;
                this.centered = centered;
            }
            @Override
            void paint(Painter g, int x, int y, int w, int h, float partialTick) {
                if (centered) g.centeredText(text, x + w / 2, y, color);
                else g.text(text, x, y, color);
            }
        }

        private static final class DividerItem extends Item {
            final int color;
            DividerItem(String id, int color) { super(id); this.color = color; }
            @Override
            void paint(Painter g, int x, int y, int w, int h, float partialTick) {
                g.fill(x, y, x + w, y + 1, color);
            }
        }

        private static final class DrawItem extends Item {
            final DrawCallback callback;
            DrawItem(String id, DrawCallback callback) { super(id); this.callback = callback; }
            @Override
            void paint(Painter g, int x, int y, int w, int h, float partialTick) {
                callback.draw(g, new Rect(x, y, w, h), partialTick);
            }
        }

        private static final class ImageItem extends Item {
            final Identifier texture;
            final Component missingText;
            ImageItem(String id, Identifier texture, Component missingText) {
                super(id);
                this.texture = texture;
                this.missingText = missingText;
            }
            @Override
            void paint(Painter g, int x, int y, int w, int h, float partialTick) {
                if (Minecraft.getInstance().getResourceManager().getResource(texture).isPresent()) {
                    g.blitFull(texture, x, y, w, h);
                } else if (missingText != null) {
                    g.centeredText(missingText, x + w / 2, y + h / 2 - 4, 0xFFFFFFFF);
                }
            }
        }
    }

    // ================= 页集合 =================

    /** 一个类里的多个 GUI（页），按 id 切换。 */
    public static final class Book {
        private final Map<String, Page> pages = new LinkedHashMap<>();
        private final List<String> order = new ArrayList<>();
        private String currentId;
        private Component defaultTitle;
        private Host host;

        /** 渲染中发起的重建请求会攒到本轮 render 结束再执行，避免渲染中途改控件列表。 */
        private boolean rendering;
        private boolean rebuildPending;

        public Page page(String pageId, int panelW, int panelH) {
            Page p = pages.get(pageId);
            if (p == null) {
                p = new Page(pageId, this, panelW, panelH);
                pages.put(pageId, p);
                order.add(pageId);
            }
            if (currentId == null) currentId = pageId;
            return p;
        }

        public Page page(String pageId) {
            Page p = pages.get(pageId);
            if (p == null) throw new IllegalArgumentException("no page: " + pageId);
            return p;
        }

        public boolean has(String pageId) { return pages.containsKey(pageId); }
        public List<String> pageIds() { return new ArrayList<>(order); }
        public String currentId() { return currentId; }
        public Page current() { return page(currentId); }

        public void show(String pageId) {
            page(pageId);  // 校验存在
            if (pageId.equals(currentId)) return;
            Page prev = pages.get(currentId);
            if (prev != null && host != null) prev.clearWidgets();
            currentId = pageId;
            requestRebuild();
        }

        public Book defaultTitle(Component title) { this.defaultTitle = title; return this; }
        public Component defaultTitle() { return defaultTitle; }

        void init(Font font, Host host) {
            this.host = host;
            current().init(font, host);
        }

        void requestRebuild() {
            if (host == null) return;              // 构造阶段：init 时自然生效
            if (rendering) { rebuildPending = true; return; }
            host.requestRebuild();
        }

        void render(Painter g, float partialTick) {
            rendering = true;
            try {
                current().render(g, partialTick);
            } finally {
                rendering = false;
                if (rebuildPending) {
                    rebuildPending = false;
                    host.requestRebuild();
                }
            }
        }
    }

    // ================= 屏幕基类 =================

    /**
     * 一个类装多个 GUI 的基类。子类只需两件事：
     *   1) 构造函数里 super(title)
     *   2) override define(book) 声明页面/元素/布局
     */
    public abstract static class PagedScreen extends Screen implements Host {
        private final Book book = new Book();
        private boolean defined;

        protected PagedScreen(Component title) {
            super(title);
            book.defaultTitle(this.title);
        }

        protected abstract void define(Book book);


        // ===== Screen 生命周期 =====
        @Override
        protected void init() {
            super.init();
            if (!defined) {
                defined = true;
                define(book);
            }
            book.init(this.font, this);
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float a) {
            // 面板由 book 画
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float a) {
            book.render(new Painter(ctx, this.font), a);
            super.extractRenderState(ctx, mouseX, mouseY, a);   // vanilla 控件画在面板之上
        }

        @Override
        public boolean isPauseScreen() { return false; }

        // ===== Host =====
        @Override public Font font() { return this.font; }
        @Override public int width() { return this.width; }
        @Override public int height() { return this.height; }
        @Override public void addButton(Button b) { addRenderableWidget(b); }
        @Override public void addEdit(EditBox e) { addRenderableWidget(e); }
        @Override public void requestRebuild() { rebuildWidgets(); }

        // ===== 便捷 =====
        protected void show(String pageId) { book.show(pageId); }
        protected Page page(String pageId) { return book.page(pageId); }
        protected Element element(String elementId) { return book.current().element(elementId); }
        protected Element element(String pageId, String elementId) {
            return book.page(pageId).element(elementId);
        }
    }

    // ================= 皮肤实现 =================

    /** 无贴图面板：阴影 + 背景 + 边框 + 内发光 + 标题栏。 */
    private static final class VectorSkin implements Skin {
        private final VectorSpec spec;
        VectorSkin(VectorSpec spec) { this.spec = spec; }

        @Override
        public int headerHeight() { return spec.headerHeight; }

        @Override
        public void paint(Painter g, int x, int y, int w, int h, Component title) {
            int px = x, py = y, pr = x + w, pb = y + h;
            int hh = spec.headerHeight;

            // 阴影（由外到内逐层加深）
            for (int i = spec.shadowLayers; i >= 1; i--) {
                g.fill(px - i, py - i, pr + i, pb + i, shadowAlpha(i, spec.shadowLayers));
            }
            // 背景与边框
            g.fill(px, py, pr, pb, spec.bg);
            g.fill(px, py, pr, py + 1, spec.border);
            g.fill(px, pb - 1, pr, pb, spec.border);
            g.fill(px, py, px + 1, pb, spec.border);
            g.fill(pr - 1, py, pr, pb, spec.border);
            // 内发光
            g.fill(px + 1, py + 1, pr - 1, py + 2, spec.glow);
            g.fill(px + 1, py + 1, px + 2, pb - 1, spec.glow);
            g.fill(pr - 2, py + 1, pr - 1, pb - 1, spec.glow);
            g.fill(px + 1, pb - 2, pr - 1, pb - 1, spec.glow);
            // 标题栏
            g.fill(px + 1, py + 1, pr - 1, py + hh, spec.headerBg);
            g.fill(px + 1, py + hh, pr - 1, py + hh + 1, spec.accent);
            if (title != null) {
                g.centeredText(spec.decorate(title), px + w / 2, py + 8, 0xFFFFFFFF);
            }
        }

        private static int shadowAlpha(int layer, int layers) {
            if (layers == 3) {
                switch (layer) {
                    case 3: return 0x40000000;
                    case 2: return 0x50000000;
                    default: return 0x80000000;
                }
            }
            int a = Math.min(0xF0, 0x40 + 0x20 * (layers - layer));
            return (a << 24);
        }
    }

    /** 九宫格：四角不拉伸，四边单轴拉伸，中间双轴拉伸。 */
    private static final class NineSliceSkin implements Skin {
        private final Identifier tex;
        private final int l, t, r, b, texW, texH;

        NineSliceSkin(Identifier tex, int l, int t, int r, int b, int texW, int texH) {
            this.tex = tex;
            this.l = l;
            this.t = t;
            this.r = r;
            this.b = b;
            this.texW = texW;
            this.texH = texH;
        }

        @Override
        public int headerHeight() { return 0; }

        @Override
        public void paint(Painter g, int x, int y, int w, int h, Component title) {
            int x0 = x, y0 = y, x1 = x + w, y1 = y + h;
            int ix0 = x0 + l, iy0 = y0 + t, ix1 = x1 - r, iy1 = y1 - b;
            int tx1 = texW - r, ty1 = texH - b;

            // 中心
            g.blit(tex, ix0, iy0, ix1, iy1, u(l), u(tx1), v(t), v(ty1));
            // 四条边
            g.blit(tex, ix0, y0, ix1, iy0, u(l), u(tx1), v(0), v(t));
            g.blit(tex, ix0, iy1, ix1, y1, u(l), u(tx1), v(ty1), v(texH));
            g.blit(tex, x0, iy0, ix0, iy1, u(0), u(l), v(t), v(ty1));
            g.blit(tex, ix1, iy0, x1, iy1, u(tx1), u(texW), v(t), v(ty1));
            // 四角
            g.blit(tex, x0, y0, ix0, iy0, u(0), u(l), v(0), v(t));
            g.blit(tex, ix1, y0, x1, iy0, u(tx1), u(texW), v(0), v(t));
            g.blit(tex, x0, iy1, ix0, y1, u(0), u(l), v(ty1), v(texH));
            g.blit(tex, ix1, iy1, x1, y1, u(tx1), u(texW), v(ty1), v(texH));
        }

        private float u(int px) { return texW == 0 ? 0f : px / (float) texW; }
        private float v(int py) { return texH == 0 ? 0f : py / (float) texH; }
    }

    /** 整张贴图铺满。 */
    private static final class FullTextureSkin implements Skin {
        private final Identifier tex;
        FullTextureSkin(Identifier tex) { this.tex = tex; }

        @Override public int headerHeight() { return 0; }

        @Override
        public void paint(Painter g, int x, int y, int w, int h, Component title) {
            g.blitFull(tex, x, y, w, h);
        }
    }

    /** 什么都不画。 */
    private static final class NoSkin implements Skin {
        static final NoSkin INSTANCE = new NoSkin();
        @Override public int headerHeight() { return 0; }
        @Override public void paint(Painter g, int x, int y, int w, int h, Component title) {}
    }
}