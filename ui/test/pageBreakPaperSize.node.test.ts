import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { globals, resetInjectorGlobals } from './injectorHarness';

// page-break-paper-size.js adds "Paper Size" to the context menu of a page break in Polarion's document
// editor, and saves the choice as a parameter of the page break's id, which is all Polarion saves of it
// next to its orientation (see the header of the script). These tests draw the parts of the editor it
// relies on the way Polarion draws them: the page break in the editor's iframe, the menu as a GWT menu bar
// in a popup appended to the main page, its Orientation submenu as a second popup.
//
// The script is loaded once for the whole file: what it listens to - the main page, its body - outlives the
// reset of the page between tests, so a second copy would answer the same menu as the first.
//
// The import specifier must be written out in full at every call site - see injectorHarness.ts.

interface PaperSizeApi {
  paperSizeOf: (id: string | null) => string | null;
  withPaperSize: (id: string, size: string | null) => string;
}

const PAGE_BREAK_ID = 'polarion_wiki macro name=page_break;params=uid=1';

const api = (): PaperSizeApi => globals().pdfExporterPageBreakPaperSize as PaperSizeApi;

const load = async (): Promise<void> => {
  await import('../../src/main/resources/webapp/pdf-exporter/js/page-break-paper-size.js');
};

const mouse = (type: string, target: EventTarget): void => {
  target.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true }));
};

/** The editor's iframe with page breaks in it, which the pointer has gone over, as it does before a click in it. */
const editorWithPageBreaks = (ids: string[], landscape = false): HTMLElement[] => {
  const frame = document.createElement('iframe');
  frame.className = 'polarion-dle-RichTextArea';
  document.body.appendChild(frame);
  const editor = frame.contentDocument!;
  editor.body.innerHTML = ids
    .map(
      (id) =>
        `<div class="polarion-dle-pageBreak" id="${id}" data-is-landscape="${landscape}"><img id="polarion_type_icon"></div>`,
    )
    .join('');
  mouse('mouseover', frame);
  return Array.from(editor.querySelectorAll<HTMLElement>('.polarion-dle-pageBreak'));
};

const editorWithAPageBreak = (id = PAGE_BREAK_ID, landscape = false): HTMLElement =>
  editorWithPageBreaks([id], landscape)[0];

/** A button of the editor's toolbar, which is in the main page. */
const toolbarButton = (icon: string): HTMLElement => {
  const button = document.createElement('button');
  button.className = 'polarion-dle-toolbar-Button polarion-dle-toolbar-Button-enabled';
  button.innerHTML = `<img src="/polarion/ria/images/dle/${icon}.png">`;
  document.body.appendChild(button);
  return button;
};

const press = (target: Window | Document, keyCode: number, modifiers: KeyboardEventInit = {}): void => {
  const event = new KeyboardEvent('keydown', { bubbles: true, cancelable: true, ...modifiers });
  // What Polarion reads of a key, and what KeyboardEventInit has no name for
  Object.defineProperty(event, 'keyCode', { value: keyCode });
  target.dispatchEvent(event);
};

const menuItem = (label: string, submenu: boolean, disabled = false): string =>
  `<tr><td class="polarion-MenuButton${disabled ? ' polarion-MenuButton-disabled' : ''}" role="menuitem"${submenu ? ' aria-haspopup="true"' : ''}>` +
  `<span class="polarion-MenuButton-Label">${label}</span></td>` +
  (submenu ? '<td class="subMenuIcon"></td>' : '') +
  '</tr>';

interface MenuOptions {
  orientationDisabled?: boolean;
  /** Whether hovering Orientation opens its submenu, as it does in the Polarion this was written for. */
  orientationSubmenu?: boolean;
  /** What happens while Polarion turns the page break, called with a click on Portrait or Landscape. */
  onPick?: () => void;
}

/**
 * What Polarion appends to the main page when the menu of a page break opens. Its Orientation row opens the
 * Orientation submenu on hover, and the two items of it record a click.
 */
const openContextMenu = ({
  orientationDisabled = false,
  orientationSubmenu = true,
  onPick = () => {},
}: MenuOptions = {}): {
  popup: HTMLElement;
  picked: string[];
} => {
  const picked: string[] = [];
  const popup = document.createElement('div');
  popup.className = 'polarion-dle-TypeIconContextPopup';
  popup.innerHTML =
    '<div class="popupContent"><div role="menubar" class="polarion-MenuButton-Menu"><table><tbody>' +
    menuItem('Delete', false) +
    menuItem('Insert', true) +
    menuItem('Orientation', true, orientationDisabled) +
    '</tbody></table></div></div>';
  const items = popup.querySelectorAll<HTMLElement>('td[role="menuitem"]');
  const orientation = items[items.length - 1];
  orientation.addEventListener('mouseover', () => {
    if (!orientationSubmenu) {
      return;
    }
    const submenu = document.createElement('div');
    submenu.className = 'gwt-MenuBarPopup';
    submenu.innerHTML =
      '<table><tbody>' + menuItem('Portrait', false) + menuItem('Landscape', false) + '</tbody></table>';
    submenu.querySelectorAll<HTMLElement>('td[role="menuitem"]').forEach((item) =>
      item.addEventListener('click', () => {
        picked.push(item.textContent!);
        onPick();
      }),
    );
    document.body.appendChild(submenu);
  });
  // Hovering an item without a submenu is what closes Polarion's open submenu
  items[0].addEventListener('mouseover', () =>
    document.querySelectorAll('.gwt-MenuBarPopup:not(#pdf-exporter-paper-size-menu)').forEach((open) => open.remove()),
  );
  document.body.appendChild(popup);
  return { popup, picked };
};

/** The mutation observer reports an added popup in a microtask. */
const flushObserver = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

const paperSizeRow = (popup: HTMLElement): HTMLElement | null =>
  popup.querySelector<HTMLElement>('#pdf-exporter-paper-size');

const paperSizeMenu = (): HTMLElement | null => document.getElementById('pdf-exporter-paper-size-menu');

/** The paper size chosen since the last save: null when none was, empty for Default. */
const chosen = (pageBreak: HTMLElement): string | null => pageBreak.getAttribute('data-pdf-paper-size');

const choice = (label: string): HTMLElement =>
  Array.from(paperSizeMenu()!.querySelectorAll<HTMLElement>('td[role="menuitem"]')).find(
    (item) => item.textContent === label,
  )!;

describe('page-break-paper-size.js', () => {
  let consoleError: ReturnType<typeof vi.spyOn>;

  beforeAll(async () => {
    vi.resetModules();
    delete globals().pdfExporterPageBreakPaperSize;
    await load();
  });

  beforeEach(() => {
    resetInjectorGlobals();
    consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    consoleError.mockRestore();
  });

  it('is loaded once however often its tag is', async () => {
    const first = api();
    vi.resetModules();

    await load();

    expect(api()).toBe(first);
  });

  describe('the paper size in the id of a page break', () => {
    it('reads the paper size the id names', () => {
      expect(api().paperSizeOf(`${PAGE_BREAK_ID}|pdfPaperSize=A3`)).toBe('A3');
      expect(api().paperSizeOf('polarion_wiki macro name=page_break;params=pdfPaperSize=JIS_B4|uid=2')).toBe('JIS_B4');
    });

    it.each([
      null,
      '',
      PAGE_BREAK_ID,
      'polarion_wiki macro name=page_break',
      `${PAGE_BREAK_ID}|pdfPaperSize=A0`,
      `${PAGE_BREAK_ID}|pdfPaperSize=a3`,
    ])('reads no paper size from %s', (id) => {
      expect(api().paperSizeOf(id)).toBeNull();
    });

    it('sets the paper size and keeps every other parameter', () => {
      expect(api().withPaperSize(PAGE_BREAK_ID, 'A3')).toBe(`${PAGE_BREAK_ID}|pdfPaperSize=A3`);
      expect(api().withPaperSize(`${PAGE_BREAK_ID}|pdfPaperSize=A3|other=1`, 'B4')).toBe(
        `${PAGE_BREAK_ID}|other=1|pdfPaperSize=B4`,
      );
      expect(api().withPaperSize('polarion_wiki macro name=page_break', 'A3')).toBe(
        'polarion_wiki macro name=page_break;params=pdfPaperSize=A3',
      );
    });

    it('removes the paper size, and the parameters with it when it was the only one', () => {
      expect(api().withPaperSize(`${PAGE_BREAK_ID}|pdfPaperSize=A3`, null)).toBe(PAGE_BREAK_ID);
      expect(api().withPaperSize('polarion_wiki macro name=page_break;params=pdfPaperSize=A3', null)).toBe(
        'polarion_wiki macro name=page_break',
      );
    });
  });

  describe('the context menu of a page break', () => {
    it('adds Paper Size under Orientation', async () => {
      mouse('mousedown', editorWithAPageBreak().querySelector('img')!);
      const { popup } = openContextMenu();
      await flushObserver();

      const labels = Array.from(popup.querySelectorAll('.polarion-MenuButton-Label')).map((label) => label.textContent);
      expect(labels).toEqual(['Delete', 'Insert', 'Orientation', 'Paper Size']);
      expect(paperSizeRow(popup)!.getAttribute('aria-haspopup')).toBe('true');
    });

    it('leaves the menu of anything else alone', async () => {
      const pageBreak = editorWithAPageBreak();
      const paragraph = pageBreak.ownerDocument.createElement('p');
      pageBreak.ownerDocument.body.appendChild(paragraph);
      mouse('mousedown', paragraph);
      const { popup } = openContextMenu();
      await flushObserver();

      expect(paperSizeRow(popup)).toBeNull();
    });

    it('shows the paper sizes on hover, with a checkmark at the one the page break has', async () => {
      mouse('mousedown', editorWithAPageBreak(`${PAGE_BREAK_ID}|pdfPaperSize=A3`));
      const { popup } = openContextMenu();
      await flushObserver();

      mouse('mouseover', paperSizeRow(popup)!);

      const items = Array.from(paperSizeMenu()!.querySelectorAll<HTMLElement>('td[role="menuitem"]'));
      expect(items.map((item) => item.textContent)).toEqual([
        'Default',
        'A5',
        'A4',
        'A3',
        'B5',
        'B4',
        'JIS-B5',
        'JIS-B4',
        'Letter',
        'Legal',
        'Ledger',
      ]);
      expect(
        items.filter((item) => item.querySelector('img.polarion-MenuButton-Icon')).map((item) => item.textContent),
      ).toEqual(['A3']);
      // Inside the popup of the menu: a mousedown outside it is what makes Polarion close the menu
      expect(popup.contains(paperSizeMenu())).toBe(true);
    });

    it.each([
      ['beside its row', 100, '40px'],
      ['above its row where the window ends below it', 700, `${40 - (740 + 300 - 768)}px`],
      ['at the top of a window too low for it', 700, '-700px', 200],
    ])('opens the paper sizes %s', async (_, popupTop, top, windowHeight = 768) => {
      mouse('mousedown', editorWithAPageBreak());
      const { popup } = openContextMenu();
      await flushObserver();
      const box = (y: number, height: number): DOMRect => ({ top: y, left: 0, right: 80, height }) as DOMRect;
      popup.getBoundingClientRect = () => box(popupTop, 160);
      paperSizeRow(popup)!.closest('tr')!.getBoundingClientRect = () => box(popupTop + 40, 30);
      const boxes = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue(box(0, 300));
      vi.stubGlobal('innerHeight', windowHeight);

      mouse('mouseover', paperSizeRow(popup)!);

      expect(paperSizeMenu()!.style.top).toBe(top);
      boxes.mockRestore();
      vi.unstubAllGlobals();
    });

    it('closes the Orientation submenu when the paper sizes open', async () => {
      mouse('mousedown', editorWithAPageBreak());
      const { popup } = openContextMenu();
      await flushObserver();
      mouse('mouseover', popup.querySelectorAll<HTMLElement>('td[role="menuitem"]')[2]);
      expect(document.querySelectorAll('.gwt-MenuBarPopup')).toHaveLength(1);

      mouse('mouseover', paperSizeRow(popup)!);

      expect(Array.from(document.querySelectorAll('.gwt-MenuBarPopup')).map((open) => open.id)).toEqual([
        'pdf-exporter-paper-size-menu',
      ]);
    });

    it('closes the paper sizes when the pointer goes to another row', async () => {
      mouse('mousedown', editorWithAPageBreak());
      const { popup } = openContextMenu();
      await flushObserver();
      mouse('mouseover', paperSizeRow(popup)!);

      mouse('mouseover', popup.querySelectorAll<HTMLElement>('td[role="menuitem"]')[0]);

      expect(paperSizeMenu()).toBeNull();
    });

    it.each([
      [false, 'Portrait'],
      [true, 'Landscape'],
    ])(
      'sets a paper size and picks the orientation the page break has (landscape: %s), which is what makes the editor save it',
      async (landscape, orientation) => {
        const pageBreak = editorWithAPageBreak(PAGE_BREAK_ID, landscape);
        mouse('mousedown', pageBreak);
        const { popup, picked } = openContextMenu();
        await flushObserver();
        mouse('mouseover', paperSizeRow(popup)!);

        mouse('click', choice('A3'));

        expect(chosen(pageBreak)).toBe('A3');
        expect(picked).toEqual([orientation]);
        expect(paperSizeMenu()).toBeNull();
      },
    );

    // Undo finds the page break by its id, and puts back the element as it was when the command started
    it('leaves the id as it is, and the page break without the paper size until the command is done', async () => {
      const pageBreak = editorWithAPageBreak();
      const before = pageBreak.outerHTML;
      let whenPicked = '';
      mouse('mousedown', pageBreak);
      const { popup } = openContextMenu({ onPick: () => (whenPicked = pageBreak.outerHTML) });
      await flushObserver();
      mouse('mouseover', paperSizeRow(popup)!);

      mouse('click', choice('A3'));

      expect(whenPicked).toBe(before);
      expect(pageBreak.id).toBe(PAGE_BREAK_ID);
    });

    it('has the checkmark at the paper size chosen, before it is saved', async () => {
      const pageBreak = editorWithAPageBreak(`${PAGE_BREAK_ID}|pdfPaperSize=A3`);
      const checked = async (): Promise<string | undefined> => {
        document.querySelectorAll('.polarion-dle-TypeIconContextPopup').forEach((open) => open.remove());
        mouse('mousedown', pageBreak);
        const { popup } = openContextMenu();
        await flushObserver();
        mouse('mouseover', paperSizeRow(popup)!);
        return paperSizeMenu()!.querySelector('img.polarion-MenuButton-Icon')!.closest('td')!.textContent!;
      };
      expect(await checked()).toBe('A3');

      mouse('click', choice('B4'));
      expect(await checked()).toBe('B4');

      mouse('click', choice('Default'));
      expect(await checked()).toBe('Default');
    });

    it('takes the paper size away with Default', async () => {
      const pageBreak = editorWithAPageBreak(`${PAGE_BREAK_ID}|pdfPaperSize=A3`);
      mouse('mousedown', pageBreak);
      const { popup, picked } = openContextMenu();
      await flushObserver();
      mouse('mouseover', paperSizeRow(popup)!);

      mouse('click', choice('Default'));

      expect(chosen(pageBreak)).toBe('');
      expect(picked).toEqual(['Portrait']);
    });

    it('leaves the page break as it was when it cannot make the editor save it', async () => {
      const pageBreak = editorWithAPageBreak();
      mouse('mousedown', pageBreak);
      // An Orientation which opens no submenu, as a later Polarion might draw its menu
      const { popup } = openContextMenu({ orientationSubmenu: false });
      await flushObserver();
      mouse('mouseover', paperSizeRow(popup)!);

      mouse('click', choice('A3'));

      expect(chosen(pageBreak)).toBeNull();
      expect(consoleError).toHaveBeenCalledWith(
        expect.stringContaining('Orientation submenu of the page break was not found'),
      );
    });

    it('offers no paper sizes where the orientation cannot be changed', async () => {
      mouse('mousedown', editorWithAPageBreak());
      const { popup } = openContextMenu({ orientationDisabled: true });
      await flushObserver();

      mouse('mouseover', paperSizeRow(popup)!);

      expect(paperSizeMenu()).toBeNull();
    });
  });

  describe('a save of the document', () => {
    // Polarion numbers the page breaks a save adds, and to Polarion one with another id is an added one. It
    // compares whole ids while it does, so it would give uid=1 to a page break with a paper size next to the one
    // with uid=1 and none, which its REST API then takes for the same part of the document twice.
    const PARAMS = 'polarion_wiki macro name=page_break;params=';
    const KEY_S = 83;
    const KEY_A = 65;

    const paramsOf = (pageBreaks: HTMLElement[]): string[] =>
      pageBreaks.map((pageBreak) => pageBreak.id.substring(PARAMS.length));

    /** The parameters with every uid the next save replaces written as "new", once each of them is known to differ. */
    const named = (pageBreaks: HTMLElement[]): string[] => {
      const uids = paramsOf(pageBreaks).map((params) => /uid=([^|]*)/.exec(params)![1]);
      expect(new Set(uids).size).toBe(uids.length);
      return paramsOf(pageBreaks).map((params) => params.replace(/uid=paperSize\d+/, 'uid=new'));
    };

    const editor = (...params: string[]): HTMLElement[] => editorWithPageBreaks(params.map((each) => PARAMS + each));

    it.each<[string, (pageBreaks: HTMLElement[]) => void]>([
      ['the button of the toolbar', () => mouse('click', toolbarButton('save').querySelector('img')!)],
      ['Ctrl+S in the editor', ([first]) => press(first.ownerDocument.defaultView!, KEY_S, { ctrlKey: true })],
      ['Cmd+S in the main page', () => press(window, KEY_S, { metaKey: true })],
    ])('has all page breaks numbered together, by %s', (_, save) => {
      const pageBreaks = editor('uid=1', 'uid=client1', 'uid=3|pdfPaperSize=A3', 'uid=4|other=1');

      save(pageBreaks);

      expect(named(pageBreaks)).toEqual(['uid=new', 'uid=new', 'uid=new|pdfPaperSize=A3', 'uid=new|other=1']);
    });

    it('writes the paper sizes chosen into the ids, and has all page breaks numbered together for it', () => {
      const pageBreaks = editor(
        'uid=1',
        'uid=2|pdfPaperSize=A3',
        'uid=3|pdfPaperSize=A3|other=1',
        'uid=4|pdfPaperSize=B4',
      );
      ['A3', 'B4', ''].forEach((size, index) => pageBreaks[index].setAttribute('data-pdf-paper-size', size));

      mouse('click', toolbarButton('save'));

      expect(named(pageBreaks)).toEqual([
        'uid=new|pdfPaperSize=A3',
        'uid=new|pdfPaperSize=B4',
        'uid=new|other=1',
        'uid=new|pdfPaperSize=B4',
      ]);
    });

    it('has the paper sizes written by Ctrl+S in the editor of a comment, which opens with the focus in it', async () => {
      const pageBreaks = editor('uid=1');
      pageBreaks[0].setAttribute('data-pdf-paper-size', 'A3');
      const comment = document.createElement('iframe');
      comment.className = 'polarion-rte-RichTextArea';
      document.body.appendChild(comment);
      pageBreaks[0].ownerDocument.defaultView!.dispatchEvent(new Event('blur'));
      await new Promise((resolve) => setTimeout(resolve, 0));

      press(comment.contentWindow!, KEY_S, { ctrlKey: true });

      expect(named(pageBreaks)).toEqual(['uid=new|pdfPaperSize=A3']);
    });

    it('has the page breaks renamed before Polarion handles the key, although Polarion listened first', () => {
      const saved: string[] = [];
      const frame = document.createElement('iframe') as HTMLIFrameElement & { __gwt_handler?: () => void };
      frame.className = 'polarion-dle-RichTextArea';
      document.body.appendChild(frame);
      frame.contentDocument!.body.innerHTML = `<div class="polarion-dle-pageBreak" id="${PARAMS}uid=client1|pdfPaperSize=A3"></div>`;
      const pageBreaks = Array.from(frame.contentDocument!.querySelectorAll<HTMLElement>('.polarion-dle-pageBreak'));
      // What GWT does as soon as the editor is there, which is before the pointer goes over it
      frame.__gwt_handler = () => saved.push(...named(pageBreaks));
      frame.contentWindow!.addEventListener('keydown', frame.__gwt_handler, true);
      mouse('mouseover', frame);

      press(frame.contentWindow!, KEY_S, { ctrlKey: true });

      expect(saved).toEqual(['uid=new|pdfPaperSize=A3']);
    });

    it('has page breaks numbered anew which an editor without this script gave the same uid', () => {
      const pageBreaks = editor('uid=1|pdfPaperSize=A5', 'uid=1|pdfPaperSize=A3', 'uid=1');

      mouse('click', toolbarButton('save'));

      expect(named(pageBreaks)).toEqual(['uid=new|pdfPaperSize=A5', 'uid=new|pdfPaperSize=A3', 'uid=new']);
    });

    it.each([
      ['no page break is added or changed', ['uid=1', 'uid=2|pdfPaperSize=A3']],
      ['no page break has a paper size', ['uid=1', 'uid=client1']],
      ['the paper size chosen is the one saved', ['uid=1', 'uid=2|pdfPaperSize=A3'], 'A3'],
    ])('leaves the ids alone when %s', (_, params, size?: string) => {
      const pageBreaks = editor(...params);
      if (size) {
        pageBreaks[1].setAttribute('data-pdf-paper-size', size);
      }

      mouse('click', toolbarButton('save'));

      expect(paramsOf(pageBreaks)).toEqual(params);
    });

    it('is not what another button of the toolbar or another key does', () => {
      const params = ['uid=1', 'uid=client1|pdfPaperSize=A3'];
      const pageBreaks = editor(...params);

      mouse('click', toolbarButton('undo'));
      press(window, KEY_S);
      press(window, KEY_A, { ctrlKey: true });
      press(pageBreaks[0].ownerDocument.defaultView!, KEY_A, { ctrlKey: true });

      expect(paramsOf(pageBreaks)).toEqual(params);
    });

    // Undo finds what it restores by its id
    it.each<[string, (pageBreaks: HTMLElement[]) => void]>([
      ['a click in the editor', ([first]) => mouse('mousedown', first)],
      ['a key in the editor', ([first]) => press(first.ownerDocument.defaultView!, KEY_A)],
      ['a button of the toolbar', () => mouse('mousedown', toolbarButton('undo'))],
    ])('which did not take place gives the page breaks their ids back, at %s', (_, next) => {
      const params = ['uid=1', 'uid=client1|pdfPaperSize=A3'];
      const pageBreaks = editor(...params);
      mouse('click', toolbarButton('save'));
      expect(paramsOf(pageBreaks)).not.toEqual(params);

      next(pageBreaks);

      expect(paramsOf(pageBreaks)).toEqual(params);
    });
  });
});
