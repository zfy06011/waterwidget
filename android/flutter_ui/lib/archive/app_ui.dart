// Adapted for WaterWidget on 2026-11-28 from Wenku8 Flutter e3f8270. See assets/licenses/WaterWidget-archive.txt.
import 'dart:math' as math;

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'archive_design.dart';
import 'archive_entry.dart';
import 'glass_optics.dart';
import 'glass_palette.dart';
import 'motion_ui.dart';
import 'native_effects.dart';
import 'scroll_edge_blur.dart';
import 'scroll_starfield.dart';
export 'archive_design.dart';
export 'motion_ui.dart';
export 'loading_ui.dart' show ArchiveShelfSkeleton;

const ink = Color(0xFF181818);
const accent = Color(0xFF202020);
const canvas = ArchiveDesign.background;
const hairline = Color(0xFFD8DBD5);

/// Live appearance values are shared by controls, navigation and scroll edges.
class GlassAppearance extends InheritedWidget {
  const GlassAppearance({
    super.key,
    required super.child,
    this.blur = 8,
    this.opacity = .87,
  });

  final double blur;
  final double opacity;

  static GlassAppearance of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<GlassAppearance>() ??
      const GlassAppearance(child: SizedBox.shrink());

  static Color tintOf(BuildContext context, {required double opacity}) =>
      Theme.of(context).extension<GlassPalette>()?.tint ??
      ArchiveDesign.glassTint(Theme.of(context).brightness, opacity: opacity);

  @override
  bool updateShouldNotify(GlassAppearance oldWidget) =>
      blur != oldWidget.blur || opacity != oldWidget.opacity;
}

/// System icons follow the app's resolved theme, including a manual theme
/// choice that differs from Android's setting. Page backgrounds paint below
/// transparent bars; SafeArea only insets interactive/readable content.
SystemUiOverlayStyle novelSystemUiStyle(Brightness brightness) {
  final dark = brightness == Brightness.dark;
  return SystemUiOverlayStyle(
    statusBarColor: Colors.transparent,
    statusBarIconBrightness: dark ? Brightness.light : Brightness.dark,
    statusBarBrightness: brightness,
    systemStatusBarContrastEnforced: false,
    systemNavigationBarColor: Colors.transparent,
    systemNavigationBarDividerColor: Colors.transparent,
    systemNavigationBarIconBrightness: dark
        ? Brightness.light
        : Brightness.dark,
    systemNavigationBarContrastEnforced: false,
  );
}

ThemeData novelTheme(Brightness brightness, {String? fontFamily}) {
  final dark = brightness == Brightness.dark;
  final baseScheme = ColorScheme.fromSeed(
    seedColor: accent,
    brightness: brightness,
    dynamicSchemeVariant: DynamicSchemeVariant.monochrome,
    primary: dark ? Colors.white : ink,
    onPrimary: dark ? ink : Colors.white,
    surface: dark ? ArchiveDesign.darkSurface : ArchiveDesign.surface,
    onSurface: dark ? ArchiveDesign.darkInk : ink,
    onSurfaceVariant: dark ? ArchiveDesign.darkMuted : const Color(0xFF646B62),
  );
  final scheme = dark
      ? baseScheme.copyWith(
          surfaceDim: ArchiveDesign.darkBackground,
          surfaceBright: ArchiveDesign.darkRaisedHigh,
          surfaceContainerLowest: ArchiveDesign.darkBackground,
          surfaceContainerLow: ArchiveDesign.darkSurface,
          surfaceContainer: ArchiveDesign.darkRaised,
          surfaceContainerHigh: const Color(0xFF333333),
          surfaceContainerHighest: ArchiveDesign.darkRaisedHigh,
          outline: const Color(0xFF7A7A7A),
          outlineVariant: ArchiveDesign.darkOutline,
          surfaceTint: Colors.transparent,
        )
      : baseScheme;
  return ThemeData(
    useMaterial3: true,
    brightness: brightness,
    colorScheme: scheme,
    scaffoldBackgroundColor: dark ? ArchiveDesign.darkBackground : canvas,
    cupertinoOverrideTheme: CupertinoThemeData(
      brightness: brightness,
      primaryColor: scheme.primary,
      primaryContrastingColor: scheme.onPrimary,
      scaffoldBackgroundColor: scheme.surface,
    ),
    splashFactory: InkRipple.splashFactory,
    textTheme: ThemeData(brightness: brightness).textTheme.apply(
      fontFamily: fontFamily,
      bodyColor: dark ? ArchiveDesign.darkInk : ink,
      displayColor: dark ? ArchiveDesign.darkInk : ink,
    ),
    dividerColor: dark ? ArchiveDesign.darkOutline : hairline,
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: scheme.surface,
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(ArchiveDesign.panelRadius),
        borderSide: BorderSide(
          color: dark ? ArchiveDesign.darkOutline : hairline,
        ),
      ),
    ),
    snackBarTheme: SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      elevation: 0,
      backgroundColor: scheme.inverseSurface,
      contentTextStyle: TextStyle(color: scheme.onInverseSurface, height: 1.5),
      actionTextColor: scheme.onInverseSurface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(ArchiveDesign.panelRadius),
      ),
    ),
  );
}

class Atmosphere extends StatelessWidget {
  const Atmosphere({
    super.key,
    required this.child,
    this.headerBackground,
    this.shareGlass = false,
    this.archiveBackdrop = true,
  });
  final Widget child;
  final Widget? headerBackground;
  final bool shareGlass;
  final bool archiveBackdrop;

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final content = headerBackground == null
        ? child
        : Stack(
            fit: StackFit.expand,
            children: [
              Positioned.fill(
                child: IgnorePointer(
                  child: RepaintBoundary(child: headerBackground),
                ),
              ),
              child,
            ],
          );
    final background = archiveBackdrop
        ? Stack(
            fit: StackFit.expand,
            children: [
              const Positioned.fill(child: ArchiveBackdrop()),
              content,
            ],
          )
        : content;
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: dark
              ? [ArchiveDesign.darkBackground, ArchiveDesign.darkSurface]
              : [ArchiveDesign.surface, ArchiveDesign.background],
        ),
      ),
      child: ScrollReactiveStarfield(
        enabled: !MediaQuery.disableAnimationsOf(context),
        color: Theme.of(context).colorScheme.onSurface,
        opacity: dark ? .14 : .075,
        child: NativeScrollEdgeGroup(
          child: shareGlass ? NativeGlassGroup(child: background) : background,
        ),
      ),
    );
  }
}

/// Route titles are centered on the navigation plane, not on the space left
/// over after the back button. Both sides reserve the wider control group.
class ArchiveHeaderBar extends StatelessWidget {
  const ArchiveHeaderBar({
    super.key,
    required this.title,
    required this.leading,
    this.actions = const [],
  });

  final Widget title;
  final Widget leading;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) => SizedBox(
    height: 48,
    child: CustomMultiChildLayout(
      delegate: _ArchiveHeaderLayout(),
      children: [
        LayoutId(id: 'leading', child: leading),
        LayoutId(id: 'title', child: title),
        LayoutId(
          id: 'actions',
          child: Row(mainAxisSize: MainAxisSize.min, children: actions),
        ),
      ],
    ),
  );
}

class _ArchiveHeaderLayout extends MultiChildLayoutDelegate {
  @override
  void performLayout(Size size) {
    final sideConstraints = BoxConstraints(
      maxWidth: size.width / 2,
      maxHeight: size.height,
    );
    final leading = layoutChild('leading', sideConstraints);
    final actions = layoutChild('actions', sideConstraints);
    positionChild('leading', Offset(0, (size.height - leading.height) / 2));
    positionChild(
      'actions',
      Offset(size.width - actions.width, (size.height - actions.height) / 2),
    );
    final gutter = math.max(leading.width, actions.width) + 8;
    final title = layoutChild(
      'title',
      BoxConstraints(
        maxWidth: math.max(0, size.width - gutter * 2),
        maxHeight: size.height,
      ),
    );
    positionChild(
      'title',
      Offset((size.width - title.width) / 2, (size.height - title.height) / 2),
    );
  }

  @override
  bool shouldRelayout(_ArchiveHeaderLayout oldDelegate) => false;
}

/// Content may bounce under this header; its controls never join the scroll
/// viewport's transform or stretching overscroll layer.
class FrostedHeader extends StatelessWidget {
  const FrostedHeader({
    super.key,
    required this.child,
    this.blurBackground = true,
  });

  static const toolbarHeight = 56.0;
  static const featherHeight = 56.0;
  final Widget child;
  final bool blurBackground;

  @override
  Widget build(BuildContext context) {
    final padding = MediaQuery.paddingOf(context);
    // SafeArea can clear MediaQuery.padding, but the physical status bar still
    // needs a blurred backdrop. Insets are for controls, not the blur's clip.
    final view = View.of(context);
    final statusHeight = math.max(
      padding.top,
      view.viewPadding.top / view.devicePixelRatio,
    );
    final appearance = GlassAppearance.of(context);
    final highContrast = MediaQuery.highContrastOf(context);
    return SizedBox(
      key: const ValueKey('frosted-navigation-plane'),
      height: statusHeight + toolbarHeight + featherHeight,
      child: Stack(
        children: [
          if (!highContrast && blurBackground)
            Positioned.fill(
              child: ProgressiveBlur(
                maxSigma: appearance.blur,
                plateauHeight: statusHeight,
              ),
            ),
          if (highContrast)
            Positioned.fill(
              child: IgnorePointer(
                child: ColoredBox(color: Theme.of(context).colorScheme.surface),
              ),
            ),
          Positioned(
            top: statusHeight,
            left: padding.left + 24,
            right: padding.right + 24,
            height: toolbarHeight,
            child: NativeGlassGroup(child: GlassForeground(child: child)),
          ),
        ],
      ),
    );
  }
}

/// Reusable pinned navigation plane. The blur paints after the scrollable,
/// while its feather is pointer-transparent and never covers a button's hitbox.
class GlassHeaderLayout extends StatelessWidget {
  const GlassHeaderLayout({
    super.key,
    required this.body,
    required this.header,
    this.showHeader = true,
  });

  final Widget body;
  final Widget header;
  final bool showHeader;

  @override
  Widget build(BuildContext context) => !showHeader
      ? body
      : Stack(
          children: [
            Positioned.fill(child: body),
            Positioned(
              top: 0,
              left: 0,
              right: 0,
              child: FrostedHeader(child: header),
            ),
          ],
        );
}

/// A light scroll-edge treatment below the dock, not another glass plate.
/// It extends to the gesture area without adding an opaque footer or hitbox.
class DockUnderlay extends StatelessWidget {
  const DockUnderlay({super.key});

  @override
  Widget build(BuildContext context) {
    final bottom = MediaQuery.viewPaddingOf(context).bottom;
    final blur = GlassAppearance.of(context).blur;
    return IgnorePointer(
      child: SizedBox(
        key: const ValueKey('dock-underlay'),
        height: bottom + 52,
        child: ProgressiveBlur(
          maxSigma: math.min(3, blur * .16),
          plateauHeight: bottom,
          fromBottom: true,
        ),
      ),
    );
  }
}

class NovelScrollBehavior extends MaterialScrollBehavior {
  const NovelScrollBehavior();

  @override
  Widget buildOverscrollIndicator(
    BuildContext context,
    Widget child,
    ScrollableDetails details,
  ) => child;

  @override
  ScrollPhysics getScrollPhysics(BuildContext context) =>
      getPlatform(context) == TargetPlatform.android
      ? const NovelAndroidScrollPhysics(
          parent: BouncingScrollPhysics(
            parent: AlwaysScrollableScrollPhysics(),
          ),
        )
      : const BouncingScrollPhysics(parent: AlwaysScrollableScrollPhysics());
}

/// Keep the accepted edge bounce, but not iOS's extra motion restart dead zone
/// and carried fling acceleration on Android. Gesture-arena touch slop stays
/// unchanged; accepted drag deltas, including tiny restarts, pass through.
class NovelAndroidScrollPhysics extends ScrollPhysics {
  const NovelAndroidScrollPhysics({super.parent});
  @override
  NovelAndroidScrollPhysics applyTo(ScrollPhysics? ancestor) =>
      NovelAndroidScrollPhysics(parent: buildParent(ancestor));
  @override
  double? get dragStartDistanceMotionThreshold => null;
  @override
  double carriedMomentum(double existingVelocity) => 0;
}

/// Foreground stays crisp; the glass material itself carries the emission.
class GlassForeground extends StatelessWidget {
  const GlassForeground({super.key, required this.child});
  final Widget child;

  static List<Shadow> shadowsOf(BuildContext context) => const [];

  @override
  Widget build(BuildContext context) => child;
}

/// Navigation typography uses the same crisp foreground as glass controls.
class GlassText extends StatelessWidget {
  const GlassText(
    this.data, {
    super.key,
    this.style,
    this.maxLines,
    this.overflow,
    this.textAlign,
  });
  final String data;
  final TextStyle? style;
  final int? maxLines;
  final TextOverflow? overflow;
  final TextAlign? textAlign;
  @override
  Widget build(BuildContext context) => Text(
    data,
    maxLines: maxLines,
    overflow: overflow,
    textAlign: textAlign,
    style: (style ?? const TextStyle()).copyWith(
      shadows: GlassForeground.shadowsOf(context),
    ),
  );
}

class LiquidGlass extends StatefulWidget {
  const LiquidGlass({
    super.key,
    required this.child,
    this.radius = 28,
    this.padding = EdgeInsets.zero,
    this.onTap,
    this.semanticLabel,
    this.elevated = false,
    this.thickness = 20,
    this.blur,
    this.tintColor,
    this.tintOpacity,
    this.activation = 0,
    this.touchPosition = .5,
    this.shadowStrength = 1,
    this.preserveOptics = false,
    this.morph,
    this.transparent = false,
  });

  final Widget child;
  final double radius;
  final EdgeInsetsGeometry padding;
  final VoidCallback? onTap;
  final String? semanticLabel;
  final bool elevated;
  final double thickness;
  final double? blur;
  final Color? tintColor;
  final double? tintOpacity;
  final double activation;
  final double touchPosition;
  final double shadowStrength;
  final bool preserveOptics;
  final NativeGlassMorph? morph;
  final bool transparent;

  @override
  State<LiquidGlass> createState() => _LiquidGlassState();
}

class _LiquidGlassState extends State<LiquidGlass> {
  bool _pressed = false;
  bool _cancelledPress = false;

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final media = MediaQuery.of(context);
    final opaque = media.highContrast && !widget.transparent;
    final surface = Theme.of(context).colorScheme.surface;
    final appearance = GlassAppearance.of(context);
    final tintOpacity = widget.tintOpacity ?? appearance.opacity;
    final tint =
        widget.tintColor ??
        GlassAppearance.tintOf(context, opacity: tintOpacity);
    return AnimatedScale(
      scale: _pressed && !media.disableAnimations ? .97 : 1,
      duration: media.disableAnimations || _cancelledPress
          ? Duration.zero
          : _pressed
          ? NovelMotion.contact
          : NovelMotion.enter,
      curve: NovelMotion.settle,
      child: NativeBackdrop(
        bypass: widget.transparent,
        effect: NativeEffect.glass,
        radius: widget.radius,
        preserveOptics: widget.preserveOptics,
        morph: widget.morph,
        thickness: opaque || widget.transparent ? 0 : widget.thickness,
        // Small controls transmit the already-frosted live background without
        // two additional optical-blur passes. Overlays opt into their own
        // stronger softening; the page's scroll-edge blur remains independent.
        blur: opaque || widget.transparent ? 0 : widget.blur ?? 0,
        refractiveIndex: widget.transparent ? 1 : GlassOptics.refractiveIndex,
        activation: opaque ? 0 : widget.activation,
        touchPosition: widget.touchPosition,
        // A low, uniform lift across the entire material. No luminous rim,
        // outline, mask blur or glyph shadow; refraction remains transparent.
        emission: opaque || widget.transparent
            ? 0
            : (dark ? .024 : .010) *
                  (1 + .12 * math.max(widget.activation, _pressed ? 1 : 0)),
        tint: (opaque ? surface : tint).withValues(
          alpha: widget.transparent
              ? 0
              : opaque
              ? 1
              : tintOpacity,
        ),
        child: Stack(
          fit: StackFit.passthrough,
          children: [
            if (opaque) Positioned.fill(child: ColoredBox(color: surface)),
            Material(
              color: Colors.transparent,
              child: Semantics(
                button: widget.onTap != null,
                label: widget.semanticLabel,
                child: InkWell(
                  onTap: widget.onTap,
                  onTapCancel: widget.onTap == null
                      ? null
                      : () => _cancelledPress = true,
                  onHighlightChanged: widget.onTap == null
                      ? null
                      : (pressed) => setState(() {
                          _pressed = pressed;
                          if (pressed) _cancelledPress = false;
                        }),
                  splashFactory: NoSplash.splashFactory,
                  splashColor: Colors.transparent,
                  highlightColor: Colors.transparent,
                  hoverColor: Colors.transparent,
                  child: Padding(
                    padding: widget.padding,
                    child: GlassForeground(child: widget.child),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// A softly refracting meniscus, with no painted selection fill.
class ContentPanel extends StatefulWidget {
  const ContentPanel({
    super.key,
    required this.child,
    this.padding = const EdgeInsets.all(16),
    this.radius = ArchiveDesign.panelRadius,
    this.backgroundColor,
    this.onTap,
  });
  final Widget child;
  final EdgeInsetsGeometry padding;
  final double radius;
  final Color? backgroundColor;
  final VoidCallback? onTap;

  @override
  State<ContentPanel> createState() => _ContentPanelState();
}

class _ContentPanelState extends State<ContentPanel> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    final reduceMotion = MediaQuery.disableAnimationsOf(context);
    return AnimatedScale(
      scale: _pressed && !reduceMotion ? .975 : 1,
      duration: reduceMotion
          ? Duration.zero
          : _pressed
          ? NovelMotion.contact
          : NovelMotion.enter,
      curve: NovelMotion.settle,
      child: Material(
        color: widget.backgroundColor ?? Theme.of(context).colorScheme.surface,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(widget.radius),
          side: BorderSide(color: Theme.of(context).dividerColor, width: .7),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: widget.onTap == null
              ? null
              : () {
                  HapticFeedback.selectionClick();
                  widget.onTap!();
                },
          onHighlightChanged: widget.onTap == null
              ? null
              : (pressed) => setState(() => _pressed = pressed),
          splashFactory: NoSplash.splashFactory,
          highlightColor: Colors.transparent,
          child: ArchiveRegistration(
            child: Padding(padding: widget.padding, child: widget.child),
          ),
        ),
      ),
    );
  }
}

class JellyTapSurface extends StatefulWidget {
  const JellyTapSurface({super.key, required this.child, required this.onTap});

  final Widget child;
  final VoidCallback? onTap;

  @override
  State<JellyTapSurface> createState() => _JellyTapSurfaceState();
}

class _JellyTapSurfaceState extends State<JellyTapSurface> {
  bool _pressed = false;
  bool _cancelledPress = false;

  @override
  Widget build(BuildContext context) {
    final reduceMotion = MediaQuery.disableAnimationsOf(context);
    return AnimatedScale(
      scale: _pressed && !reduceMotion ? .985 : 1,
      // A scroll winning the gesture is not a released tap. Do not leave a
      // settling scale on the card while its list is already flinging.
      duration: reduceMotion || _cancelledPress
          ? Duration.zero
          : _pressed
          ? NovelMotion.contact
          : NovelMotion.enter,
      curve: NovelMotion.settle,
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          splashFactory: NoSplash.splashFactory,
          highlightColor: Colors.transparent,
          onTapCancel: widget.onTap == null
              ? null
              : () => _cancelledPress = true,
          onHighlightChanged: widget.onTap == null
              ? null
              : (pressed) => setState(() {
                  _pressed = pressed;
                  if (pressed) _cancelledPress = false;
                }),
          onTap: widget.onTap == null
              ? null
              : () {
                  HapticFeedback.selectionClick();
                  widget.onTap!();
                },
          child: widget.child,
        ),
      ),
    );
  }
}

/// Scope distinguishes discovery, shelf and search copies of the same book.
/// Only the tapped copy shares its identity with the destination cover.
class CoverHeroTag {
  const CoverHeroTag(this.source, this.bookId);
  final Object source;
  final String bookId;

  @override
  bool operator ==(Object other) =>
      other is CoverHeroTag &&
      identical(source, other.source) &&
      bookId == other.bookId;

  @override
  int get hashCode => Object.hash(identityHashCode(source), bookId);
}

class ArchiveCover extends StatelessWidget {
  const ArchiveCover(
    this.novel, {
    super.key,
    this.width = 120,
    this.height = 164,
    this.heroTag,
    this.isDetailCover = false,
  });
  final ShelfEntry novel;
  final double width;
  final double height;
  final Object? heroTag;
  final bool isDetailCover;

  @override
  Widget build(BuildContext context) {
    final cover = _visual();
    if (heroTag == null || MediaQuery.disableAnimationsOf(context)) {
      return cover;
    }
    return Hero(
      tag: heroTag!,
      transitionOnUserGestures: true,
      createRectTween: (begin, end) => PaperCoverRectTween.toHero(
        context: context,
        begin: begin,
        end: end,
        returning: !isDetailCover,
      ),
      flightShuttleBuilder: (context, animation, direction, from, to) {
        final pushing = direction == HeroFlightDirection.push;
        return PaperCoverFlight(
          key: ValueKey('cover-flight-${novel.id}'),
          animation:
              ModalRoute.of(direction == HeroFlightDirection.push ? to : from)
                  ?.animation ??
              animation,
          imageProvider: null,
          faceSize: Size(width, height),
          beginPlane: PaperCoverPlane.fromHero(pushing ? from : to),
          endPlane: PaperCoverPlane.fromHero(pushing ? to : from),
          beginOcclusion: PaperCoverPlane.occlusionFromHero(
            pushing ? from : to,
          ),
          endOcclusion: PaperCoverPlane.occlusionFromHero(pushing ? to : from),
          backingColor: accent,
          child: FittedBox(fit: BoxFit.fill, child: _visual()),
        );
      },
      child: cover,
    );
  }

  Widget _visual() {
    final fallback = Padding(
      padding: EdgeInsets.all(width * .11),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.end,
        children: [
          Text(
            novel.title,
            // This is printed cover artwork; the adjacent book title still
            // follows the reader's accessibility text scale.
            textScaler: TextScaler.noScaling,
            maxLines: 3,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: Colors.white,
              fontWeight: FontWeight.w700,
              fontSize: width * .16,
              height: 1.25,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            novel.publisher,
            textScaler: TextScaler.noScaling,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              color: Colors.white.withValues(alpha: .75),
              fontSize: width * .085,
            ),
          ),
        ],
      ),
    );
    return SizedBox(
      width: width,
      height: height,
      child: ClipRRect(
        borderRadius: BorderRadius.circular(ArchiveDesign.coverRadius),
        child: ColoredBox(color: accent, child: fallback),
      ),
    );
  }
}
