import { useEffect, useImperativeHandle, useRef } from 'react';
import { Editor, InputRule } from '@tiptap/core';
import { EditorContent, useEditor } from '@tiptap/react';
import StarterKit from '@tiptap/starter-kit';
import Placeholder from '@tiptap/extension-placeholder';
import TableRow from '@tiptap/extension-table-row';
import TableCell from '@tiptap/extension-table-cell';
import TableHeader from '@tiptap/extension-table-header';
import Link from '@tiptap/extension-link';
import TaskList from '@tiptap/extension-task-list';
import TaskItem from '@tiptap/extension-task-item';
import { Markdown } from 'tiptap-markdown';
import {
  documentsFromDataTransfer,
  filesFromClipboard,
  pastedFileForUpload,
} from '@/shared/lib/documentUpload';
import { shouldSendOnKey, type SendMode } from './sendMode';
import { MarkdownTable } from './markdownTable';
import './markdownComposer.css';

export interface MarkdownComposerHandle {
  focus: (options?: { preventScroll?: boolean }) => void;
  editor: Editor | null;
}

/** 一条可召回的历史输入。服务端只返回截断预览时（contentHasMore）提供 load 取全文，
 *  text 仅作占位，绝不直接写入编辑器/发送。 */
export interface ComposerHistoryEntry {
  text: string;
  load?: (signal: AbortSignal) => Promise<string>;
}

interface MarkdownComposerProps {
  /** Markdown 源文本（受控）。内部编辑 → onChange 回流；外部赋值（预填/清空）→ 同步进编辑器。 */
  value: string;
  onChange: (markdown: string) => void;
  /** 按当前发送方式偏好触发发送；是否真的发送由父级守卫（回复中/加载中等）。 */
  onSendKey: () => void;
  /** 粘贴/拖入的文件交给父级上传；剪贴板图片会先改成不重名的文件名。 */
  onFiles?: (files: File[], info?: { containsDirectory?: boolean }) => void;
  sendMode: SendMode;
  /** 本工单内本人已发送的文本（最旧在前，最新在末尾）；空输入框按 ↑ 逐条召回。 */
  history?: readonly ComposerHistoryEntry[];
  /** 历史所属会话标识；切换会话时丢弃在途的懒加载召回。 */
  historyKey?: string | number | null;
  disabled?: boolean;
  placeholder?: string;
  /** null = 自动高度（minRows 高度起步，maxHeight 封顶滚动）；数字 = 手动固定高。 */
  height: number | null;
  minHeight?: number;
  maxHeight?: number;
  handleRef?: React.MutableRefObject<MarkdownComposerHandle | null>;
}

/** 编辑器容器上暴露实例，测试用它驱动内容与断言，不必模拟真实击键。 */
function useExposeEditor(rootRef: React.RefObject<HTMLDivElement | null>, editor: Editor | null) {
  useEffect(() => {
    const el = rootRef.current;
    if (!el) return;
    (el as HTMLDivElement & { __composerEditor?: Editor | null }).__composerEditor = editor;
  }, [rootRef, editor]);
}

/**
 * 钉钉文档式的 Markdown「即输即渲染」编辑器：敲 `# `/`* `/`> `/``` 等
 * 立刻转成对应块级元素，`**粗体**`、`` `代码` `` 等行内语法在输入闭合时生效；
 * 粘贴的 Markdown 文本同样解析。文档模型与 Markdown 字符串双向同步
 * （tiptap-markdown），发送出去的仍是纯 Markdown 源文本。
 *
 * 发送键沿用既有偏好（sendMode）：
 * - shift-enter：Enter 换行（继续列表等结构），Shift+Enter 发送；
 * - enter：Enter 发送，Shift+Enter 换行；光标在列表项内时 Enter 保留默认行为
 *   （继续/退出列表），此时用发送按钮发送。
 * IME 组合期（isComposing）一律不当作发送。
 */
export function MarkdownComposer({
  value,
  onChange,
  onSendKey,
  onFiles,
  sendMode,
  history = [],
  historyKey = null,
  disabled = false,
  placeholder = '',
  height,
  minHeight = 132,
  maxHeight,
  handleRef,
}: MarkdownComposerProps) {
  const placeholderRef = useRef(placeholder);
  placeholderRef.current = placeholder;
  const rootRef = useRef<HTMLDivElement>(null);
  const lastEmittedRef = useRef<string>('');
  const editorRef = useRef<Editor | null>(null);
  const sendModeRef = useRef(sendMode);
  sendModeRef.current = sendMode;
  // 编辑器只创建一次，粘贴/拖拽回调必须走 ref 才能拿到最新父级闭包。
  const onFilesRef = useRef(onFiles);
  onFilesRef.current = onFiles;
  const disabledRef = useRef(disabled);
  disabledRef.current = disabled;
  const historyRef = useRef(history);
  historyRef.current = history;
  // 召回态游标：-1 = 未浏览；0 = 最新一条，递增即更早。仅浏览态允许方向键接管。
  const historyCursorRef = useRef(-1);
  // 程序化写入历史文本时抑制「编辑即退出召回态」的判定。
  const recallingRef = useRef(false);
  // 懒加载全文的召回：序号丢弃过期结果，AbortController 中止在途请求。
  const historySeqRef = useRef(0);
  const historyLoadRef = useRef<AbortController | null>(null);
  const discardPendingHistoryLoad = () => {
    historyLoadRef.current?.abort();
    historyLoadRef.current = null;
    historySeqRef.current += 1;
  };

  const editor = useEditor({
    extensions: [
      StarterKit,
      Placeholder.configure({ placeholder: () => placeholderRef.current }),
      MarkdownTable.configure({ resizable: false }),
      TableRow,
      TableCell,
      TableHeader,
      Link.extend({
        addInputRules() {
          return [new InputRule({
            find: /\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)$/,
            handler: ({ state, range, match }) => {
              state.tr.replaceWith(range.from, range.to,
                state.schema.text(match[1], [this.type.create({ href: match[2] })]));
            },
          })];
        },
      }).configure({ openOnClick: false }),
      TaskList,
      TaskItem.configure({ nested: true }),
      Markdown.configure({
        html: false,
        linkify: true,
        breaks: false,
        transformPastedText: true,
        transformCopiedText: false,
      }),
    ],
    content: value,
    editable: !disabled,
    editorProps: {
      handlePaste: (_view, event) => {
        if (disabledRef.current) return false;
        const files = filesFromClipboard(event.clipboardData);
        if (files.length === 0) return false;
        onFilesRef.current?.(files.map((file) => pastedFileForUpload(file)));
        // 剪贴板同时带文本时照常插入文本；纯文件粘贴已提取，阻止编辑器插入空内容。
        return !event.clipboardData?.getData('text/plain');
      },
      handleDrop: (_view, event, _slice, moved) => {
        if (disabledRef.current || moved) return false;
        if (!event.dataTransfer) return false;
        const { files, containsDirectory } = documentsFromDataTransfer(event.dataTransfer);
        if (!containsDirectory && files.length === 0) return false;
        onFilesRef.current?.(files, { containsDirectory });
        return true;
      },
    },
    onUpdate: ({ editor: current, transaction }) => {
      // setEditable 的 dispatch 未带 preventUpdate：disabled 切换（回复中/创建中）会带着
      // 编辑器当前内容触发一次 update。非文档变化的事务只在内容尚未上报时补发一次；
      // 与已上报内容一致的旧内容不回写，避免覆盖外部清空或刚回填的草稿。
      if (transaction.getMeta('preventUpdate') || !current.isEditable) return;
      // 用户真正编辑（含删空）后不能再拿方向键继续翻历史，避免覆盖刚改的内容。
      if (!recallingRef.current) {
        historyCursorRef.current = -1;
        discardPendingHistoryLoad();
      }
      const md = current.storage.markdown.getMarkdown();
      if (!transaction.docChanged && md === lastEmittedRef.current) return;
      lastEmittedRef.current = md;
      onChange(md);
    },
  });

  useEffect(() => {
    if (!editor) return;
    editor.setEditable(!disabled);
    if (disabled) {
      historyCursorRef.current = -1;
      discardPendingHistoryLoad();
    }
  }, [editor, disabled]);

  useEffect(() => {
    if (!editor) return;
    editor.view.dispatch(editor.state.tr.setMeta('preventUpdate', true));
  }, [editor, placeholder]);

  // 外部赋值同步：仅当 markdown 与编辑器当前序列化结果不一致时写回，
  // 避免打字回流（onChange → value prop）造成光标重置。
  useEffect(() => {
    if (!editor) return;
    // value 就是编辑器刚发上来的值（lastEmitted）：说明这次重渲来自 onUpdate 回流，
    // 而非外部赋值。此时即便 getMarkdown() 与 value 有瞬时不一致（序列化时点差异），
    // 也绝不能把编辑器写回旧值——那会与 onUpdate 形成回写循环，把刚清空的输入复活。
    if (value === lastEmittedRef.current) return;
    if (value === editor.storage.markdown.getMarkdown()) return;
    // setContent 不触发 onUpdate（emitUpdate=false），lastEmitted 不会自行前进；
    // 外部赋值若不记账，发送后清空（value 回到上上次的外部值 ''）会被首个
    // 判定误认成回流而跳过，预填的提示语就留在编辑器里发不出去也不消失。
    lastEmittedRef.current = value;
    historyCursorRef.current = -1;
    discardPendingHistoryLoad();
    editor.commands.setContent(value, false);
  }, [editor, value]);

  // 切换到别的会话后，旧会话仍在途的全文召回结果不能写进新会话。
  useEffect(() => {
    historyCursorRef.current = -1;
    discardPendingHistoryLoad();
  }, [historyKey]);

  useEffect(() => () => discardPendingHistoryLoad(), []);

  editorRef.current = editor ?? null;

  useImperativeHandle(handleRef, () => ({
    focus: (options?: { preventScroll?: boolean }) => {
      const view = editor?.view;
      if (!view) return;
      view.focus();
      if (!options?.preventScroll && typeof view.dom.scrollIntoView === 'function') {
        view.dom.scrollIntoView({ block: 'nearest' });
      }
    },
    editor: editor ?? null,
  }), [editor]);

  useExposeEditor(rootRef, editor);

  // 程序化写入历史文本：仅在写入期间抑制「编辑退出召回态」，写后光标落在末尾。
  const applyRecalledText = (current: Editor, text: string) => {
    recallingRef.current = true;
    try {
      if (text.length === 0) current.commands.clearContent(true);
      else current.commands.setContent(text, true);
    } finally {
      recallingRef.current = false;
    }
    current.commands.focus('end');
  };

  // 长消息的 text 只是服务端截断预览：先清空，等全文回来再写入，绝不能把预览发出去。
  const recallHistoryEntry = (current: Editor, entry: ComposerHistoryEntry) => {
    if (!entry.load) {
      applyRecalledText(current, entry.text);
      return;
    }
    applyRecalledText(current, '');
    const controller = new AbortController();
    historyLoadRef.current = controller;
    const seq = historySeqRef.current;
    entry.load(controller.signal).then((text) => {
      // 每次导航/编辑/切换都会递增序号并中止旧请求，序号不同即过期。
      if (seq !== historySeqRef.current) return;
      historyLoadRef.current = null;
      applyRecalledText(current, text);
    }).catch(() => {
      if (seq === historySeqRef.current) historyLoadRef.current = null;
    });
  };

  // ↑/↓ 历史召回：文档为空或已在浏览历史时接管方向键。输入框有手动内容时
  // 方向键保持原生的光标移动，避免抢走正在编辑的文本。
  const recallHistory = (e: React.KeyboardEvent): boolean => {
    if (e.nativeEvent.isComposing || disabledRef.current) return false;
    if (e.shiftKey || e.ctrlKey || e.metaKey || e.altKey) return false;
    if (e.key !== 'ArrowUp' && e.key !== 'ArrowDown') return false;
    const current = editorRef.current;
    if (!current) return false;
    const list = historyRef.current;
    if (list.length === 0) return false;
    const browsing = historyCursorRef.current >= 0;
    const entryAt = (cursor: number) => list[list.length - 1 - cursor];
    if (e.key === 'ArrowUp') {
      if (!browsing && current.state.doc.textContent.length > 0) return false;
      const next = Math.min(historyCursorRef.current + 1, list.length - 1);
      historyCursorRef.current = next;
      discardPendingHistoryLoad();
      recallHistoryEntry(current, entryAt(next));
      return true;
    }
    if (!browsing) return false;
    const next = Math.min(historyCursorRef.current - 1, list.length - 1);
    historyCursorRef.current = next;
    discardPendingHistoryLoad();
    if (next < 0) applyRecalledText(current, '');
    else recallHistoryEntry(current, entryAt(next));
    return true;
  };

  const sendGuard = (e: React.KeyboardEvent) => {
    if (recallHistory(e)) {
      e.preventDefault();
      e.stopPropagation();
      return;
    }
    if (e.nativeEvent.isComposing) return;
    // 回车发送模式下，光标在列表项内时回车保留「继续/退出列表」的编辑行为
    if (sendModeRef.current === 'enter' && e.key === 'Enter' && !e.shiftKey
        && selectionInListItem(editor)) {
      return;
    }
    if (!shouldSendOnKey(sendModeRef.current, e)) return;
    e.preventDefault();
    e.stopPropagation();
    onSendKey();
  };

  return (
    <div
      ref={rootRef}
      data-testid="clarification-composer-input"
      data-disabled={disabled ? 'true' : 'false'}
      className={`aw-markdown-composer${disabled ? ' is-disabled' : ''}`}
      onClick={(event) => {
        if (!disabled && !(event.target as HTMLElement).closest('.ProseMirror')) {
          editor?.view.focus();
        }
      }}
      // capture 阶段拦截发送键，抢在 ProseMirror keymap 之前
      onKeyDownCapture={sendGuard}
      style={height == null
        ? { minHeight, maxHeight: maxHeight ?? undefined, overflowY: 'auto' }
        : { height, overflowY: 'auto' }}
    >
      {/* 隐藏镜像 textarea：仅承载 placeholder/value/disabled 语义供测试断言
          （findByPlaceholderText / toHaveValue / toBeDisabled / fireEvent.change），
          同时兜底无障碍与表单语义。不可聚焦、不参与布局。 */}
      <textarea
        data-testid="clarification-composer-mirror"
        aria-hidden="true"
        tabIndex={-1}
        placeholder={placeholder}
        value={value}
        disabled={disabled}
        readOnly
        style={{
          position: 'absolute', width: 1, height: 1,
          padding: 0, border: 0, margin: 0,
          overflow: 'hidden', clip: 'rect(0 0 0 0)', clipPath: 'inset(50%)',
          whiteSpace: 'nowrap', opacity: 0,
        }}
      />
      <EditorContent editor={editor} />
    </div>
  );
}

function selectionInListItem(editor: Editor | null): boolean {
  if (!editor) return false;
  const { $from } = editor.state.selection;
  for (let depth = $from.depth; depth > 0; depth -= 1) {
    if ($from.node(depth).type.name === 'listItem') return true;
  }
  return false;
}
