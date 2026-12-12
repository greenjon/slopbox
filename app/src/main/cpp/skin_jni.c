/*
 * Folkbox - https://github.com/greenjon/folkbox
 * Copyright (C) 2026 greenjon and the Folkbox contributors
 *
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Rockbox's skin parser (lib/skin_parser, built as the standalone library
 * that checkwps and the theme editor use) behind one JNI call. The tree is
 * handed to Kotlin flattened into bytes, big-endian, as read by
 * llm.slop.folkbox.skin.SkinTree:
 *
 *   result  := 0 list | 1 int(line) string(message)
 *   list    := int(count) element*            (an element and its `next`s)
 *   element := byte(type) int(line) string(tag name, "" for none)
 *              byte(param count) param* string(text, TEXT only)
 *              int(child count) list*
 *   param   := byte(kind) byte(type code) (int | string | list | nothing)
 *   string  := int(length) bytes (UTF-8 as in the file)
 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>

#include "skin_parser.h"
#include "skin_debug.h"
#include "tag_table.h"

struct out { unsigned char *p; size_t n, cap; int failed; };

static void put(struct out *o, const void *d, size_t n)
{
    if (o->failed) return;
    if (o->n + n > o->cap) {
        size_t cap = (o->cap + n) * 2;
        unsigned char *p = realloc(o->p, cap);
        if (!p) { o->failed = 1; return; }
        o->p = p; o->cap = cap;
    }
    memcpy(o->p + o->n, d, n);
    o->n += n;
}

static void put_u8(struct out *o, int v) { unsigned char c = (unsigned char)v; put(o, &c, 1); }

static void put_i32(struct out *o, int v)
{
    unsigned char c[4] = { (unsigned char)(v >> 24), (unsigned char)(v >> 16),
                           (unsigned char)(v >> 8), (unsigned char)v };
    put(o, c, 4);
}

static void put_str(struct out *o, const char *s)
{
    int n = s ? (int)strlen(s) : 0;
    put_i32(o, n);
    if (n) put(o, s, (size_t)n);
}

static void put_list(struct out *o, struct skin_element *e);

static void put_element(struct out *o, struct skin_element *e)
{
    put_u8(o, e->type);
    put_i32(o, e->line);
    put_str(o, e->tag ? e->tag->name : NULL);
    put_u8(o, e->params_count);
    for (int i = 0; i < e->params_count; i++) {
        struct skin_tag_parameter *p = &e->params[i];
        put_u8(o, p->type);
        put_u8(o, p->type_code);
        switch (p->type) {
        case INTEGER: case DECIMAL: case PERCENT: put_i32(o, p->data.number); break;
        case STRING: put_str(o, p->data.text); break;
        case CODE: put_list(o, p->data.code); break;
        default: break;
        }
    }
    put_str(o, e->type == TEXT ? (const char *)e->data : NULL);
    put_i32(o, e->children_count);
    for (int i = 0; i < e->children_count; i++)
        put_list(o, e->children[i]);
}

static void put_list(struct out *o, struct skin_element *e)
{
    int n = 0;
    for (struct skin_element *c = e; c; c = c->next) n++;
    put_i32(o, n);
    for (struct skin_element *c = e; c; c = c->next) put_element(o, c);
}

/*
 * Windows line ends: Rockbox's parser keeps the "\r", and it then draws as the font's glyph 13 (a
 * box in most of Rockbox's fonts) after every line of a skin saved on Windows. Folkbox drops it.
 */
static void strip_cr(char *doc)
{
    char *w = doc;
    for (char *r = doc; *r; r++)
        if (!(r[0] == '\r' && r[1] == '\n')) *w++ = *r;
    *w = '\0';
}

JNIEXPORT jbyteArray JNICALL
Java_llm_slop_folkbox_skin_SkinParser_nativeParse(JNIEnv *env, jclass cls, jbyteArray jdoc)
{
    (void)cls;
    jsize len = (*env)->GetArrayLength(env, jdoc);
    char *doc = malloc((size_t)len + 1);
    if (!doc) return NULL;
    (*env)->GetByteArrayRegion(env, jdoc, 0, len, (jbyte *)doc);
    doc[len] = '\0';
    strip_cr(doc);

    struct out o = {0};
    struct skin_element *tree = skin_parse(doc);
    if (tree) {
        put_u8(&o, 0);
        put_list(&o, tree);
        skin_free_tree(tree);
    } else {
        put_u8(&o, 1);
        put_i32(&o, skin_error_line());
        put_str(&o, skin_error_message());
    }
    free(doc);
    if (o.failed) { free(o.p); return NULL; }

    jbyteArray res = (*env)->NewByteArray(env, (jsize)o.n);
    if (res) (*env)->SetByteArrayRegion(env, res, 0, (jsize)o.n, (const jbyte *)o.p);
    free(o.p);
    return res;
}
