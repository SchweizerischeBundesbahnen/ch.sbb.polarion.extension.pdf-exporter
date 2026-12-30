import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest';
import { globals, resetInjectorGlobals } from './injectorHarness';

// page-break-paper-size.js adds "Paper Size" to the context menu of a page break in Polarion's document
// editor, and keeps the choice in an attribute of the page break (see the header of the script). These tests
// draw the parts of the editor it relies on the way Polarion draws them: the page break in the editor's iframe,
// the menu as a GWT menu bar in a popup appended to the main page, its Orientation submenu as a second popup.
//
// The script is loaded once for the whole file: what it listens to - the main page, its body - outlives the
// reset of the page between tests, so a second copy would answer the same menu as the first.
//
// The import specifier must be written out in full at every call site - see injectorHarness.ts.

const PAGE_BREAK_ID = 'polarion_wiki macro name=page_break;params=uid=1';

const load = async (): Promise<void> => {
  await import('../../src/main/resources/webapp/pdf-exporter/js/page-break-paper-size.js');
};

const mouse = (type: string, target: EventTarget): void => {
  target.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true }));
};

/** The editor's iframe with a page break in it, which the pointer has gone over, as it does before a click in it. */
const editorWithAPageBreak = (paperSize: string | null = null, landscape = false): HTMLElement => {
  const frame = document.createElement('iframe');
  frame.className = 'polarion-dle-RichTextArea';
  document.body.appendChild(frame);
  const editor = frame.contentDocument!;
  const attribute = paperSize === null ? '' : ` data-pdf-paper-size="${paperSize}"`;
  editor.body.innerHTML = `<div class="polarion-dle-pageBreak" id="${PAGE_BREAK_ID}" data-is-landscape="${landscape}"${attribute}><img id="polarion_type_icon"></div>`;
  mouse('mouseover', frame);
  return editor.querySelector<HTMLElement>('.polarion-dle-pageBreak')!;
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

/** Loads the script with the server's answer to whether it keeps the paper size of a page break. */
const loadWhere = async (available: unknown, status = 200): Promise<void> => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(JSON.stringify(available), { status })));
  await load();
  await flushObserver();
  vi.unstubAllGlobals();
};

const paperSizeRow = (popup: HTMLElement): HTMLElement | null =>
  popup.querySelector<HTMLElement>('#pdf-exporter-paper-size');

const paperSizeMenu = (): HTMLElement | null => document.getElementById('pdf-exporter-paper-size-menu');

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
    await loadWhere(true);
  });

  beforeEach(() => {
    resetInjectorGlobals();
    consoleError = vi.spyOn(console, 'error').mockImplementation(() => {});
  });

  afterEach(() => {
    consoleError.mockRestore();
  });

  it('is loaded once however often its tag is', async () => {
    vi.resetModules();
    const fetchAgain = vi.fn();
    vi.stubGlobal('fetch', fetchAgain);

    await load();

    expect(fetchAgain).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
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
      mouse('mousedown', editorWithAPageBreak('A3'));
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
        const pageBreak = editorWithAPageBreak(null, landscape);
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

    // Undo puts back the element as it was when the command started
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
      const pageBreak = editorWithAPageBreak('A3');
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
      const pageBreak = editorWithAPageBreak('A3');
      mouse('mousedown', pageBreak);
      const { popup, picked } = openContextMenu();
      await flushObserver();
      mouse('mouseover', paperSizeRow(popup)!);

      mouse('click', choice('Default'));

      expect(chosen(pageBreak)).toBeNull();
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

  // Without the woven PageBreakPart, the server drops the paper sizes with the next save. What the first copy of the script
  // listens to is still there, so these tests hand a menu to the observer of a second copy.
  describe('a server which does not keep the paper size', () => {
    it.each<[string, unknown, number]>([
      ['says so', false, 200],
      ['answers with an error', 'no', 500],
    ])('is offered none when it %s', async (_, available, status) => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {});
      const observed: MutationCallback[] = [];
      vi.stubGlobal(
        'MutationObserver',
        class {
          constructor(callback: MutationCallback) {
            observed.push(callback);
          }
          observe(): void {}
        },
      );
      vi.resetModules();
      delete globals().pdfExporterPageBreakPaperSize;
      await loadWhere(available, status);
      mouse('mousedown', editorWithAPageBreak());
      const popup = document.createElement('div');
      popup.className = 'polarion-dle-TypeIconContextPopup';
      popup.innerHTML = `<div role="menubar"><table><tbody>${menuItem('Delete', false)}${menuItem('Orientation', true)}</tbody></table></div>`;

      observed[0]([{ addedNodes: [popup] } as unknown as MutationRecord], {} as MutationObserver);

      expect(paperSizeRow(popup)).toBeNull();
      expect(warn.mock.calls.length + consoleError.mock.calls.length).toBe(1);
      warn.mockRestore();
    });
  });
});
