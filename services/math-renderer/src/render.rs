use super::{Formula, Theme};
use ratex_layout::{LayoutOptions, layout, to_display_list, validate_layout};
use ratex_svg::{SvgOptions, render_to_svg};
use ratex_types::{color::Color, math_style::MathStyle};
use serde::Serialize;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(super) struct Image {
    id: u32,
    svg: String,
    width_em: f64,
    height_em: f64,
    depth_em: f64,
}

pub(super) fn formula(item: &Formula, theme: Theme) -> Result<Image, &'static str> {
    if item.source.len() > 8192 {
        return Err("LIMIT");
    }
    let ast = ratex_parser::parse(&item.source).map_err(|e| {
        if e.to_string().contains("Undefined control sequence") {
            "UNSUPPORTED_COMMAND"
        } else {
            "INVALID_FORMULA"
        }
    })?;
    let opts = LayoutOptions {
        style: if item.display {
            MathStyle::Display
        } else {
            MathStyle::Text
        },
        color: match theme {
            Theme::Light => Color::BLACK,
            Theme::Dark => Color::WHITE,
        },
        ..Default::default()
    };
    let boxes = layout(&ast, &opts);
    validate_layout(&boxes).map_err(|_| "LIMIT")?;
    let list = to_display_list(&boxes);
    if list.items.is_empty() {
        return Err("INVALID_FORMULA");
    }
    if list.items.len() > 2048 {
        return Err("LIMIT");
    }
    let svg_opts = SvgOptions {
        embed_glyphs: true,
        ..Default::default()
    };
    let pad = svg_opts.padding / svg_opts.font_size;
    let width_em = list.width + 2. * pad;
    let height_em = list.height + list.depth + 2. * pad;
    let depth_em = list.depth + pad;
    if !(0.0..=1024.).contains(&width_em)
        || !(0.0..=128.).contains(&height_em)
        || depth_em.abs() > 128.
    {
        return Err("LIMIT");
    }
    let svg = render_to_svg(&list, &svg_opts);
    if svg.len() > 512 * 1024 {
        return Err("LIMIT");
    }
    // RaTeX can emit a text element for a glyph without an outline. Only
    // whitespace is harmless here: all following glyphs have absolute positions.
    if svg.contains("<image") {
        return Err("MISSING_GLYPH");
    }
    let mut rest = svg.as_str();
    let mut paths = String::new();
    while let Some((before, text)) = rest.split_once("<text ") {
        let (_, body) = text.split_once('>').ok_or("MISSING_GLYPH")?;
        let (glyph, after) = body.split_once("</text>").ok_or("MISSING_GLYPH")?;
        if !glyph.trim().is_empty() {
            return Err("MISSING_GLYPH");
        }
        paths.push_str(before);
        rest = after;
    }
    paths.push_str(rest);
    Ok(Image {
        id: item.id,
        svg: paths,
        width_em,
        height_em,
        depth_em,
    })
}
