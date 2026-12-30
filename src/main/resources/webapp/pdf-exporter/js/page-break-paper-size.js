/*
 * "Paper Size" in the context menu of a page break in Polarion's document editor.
 *
 * Polarion lets a page break turn the section above it to landscape (Orientation, in the page break's
 * context menu), and the export prints each section on the page its page break asks for. This puts the
 * paper size of that section next to the orientation, so that a wide table can get a bigger page of its
 * own - an A3 one, say - instead of only a turned one.
 *
 * Polarion has no extension point for that menu, so the row is added when the menu opens, the way Polarion
 * draws it: a GWT menu bar in a popup of the main page. The page break itself is in the editor's iframe,
 * and the mousedown which opens the menu is what tells which page break the menu is for.
 *
 * Where the paper size is kept: in an attribute of the page break, data-pdf-paper-size, next to the attribute of its
 * orientation. The editor sends it with the page break when it saves. The server would drop it, writing a page break
 * back with the attributes it knows, so the extension weaves that class (PageBreakPartWeaver.java). Where the weaving
 * is not in effect, the paper sizes would be gone with the next save, so the row is not offered then.
 *
 * A paper size is chosen with a command of Polarion's own - the orientation the page break already has, picked in the
 * Orientation submenu, which marks the page break changed whether or not it changes. Undo puts back the whole element
 * as it was before the command, so the attribute is set when the command is done.
 *
 * Loaded by toolbar-injector.js into the main Polarion page, where Polarion draws the menu. It runs there once and
 * outlasts the documents opened, while the editor's iframe is made anew for every one of them.
 */
(function () {
    'use strict';

    if (window.pdfExporterPageBreakPaperSize) {
        return; // loaded again, by another run of toolbar-injector.js
    }

    const PAPER_SIZE = 'data-pdf-paper-size';
    const AVAILABLE_URL = '/polarion/pdf-exporter/rest/internal/page-break-paper-size/available';

    // The paper sizes of the export (PaperSize.java), named as the style packages name them
    const PAPER_SIZES = [
        {id: 'A5', name: 'A5'},
        {id: 'A4', name: 'A4'},
        {id: 'A3', name: 'A3'},
        {id: 'B5', name: 'B5'},
        {id: 'B4', name: 'B4'},
        {id: 'JIS_B5', name: 'JIS-B5'},
        {id: 'JIS_B4', name: 'JIS-B4'},
        {id: 'LETTER', name: 'Letter'},
        {id: 'LEGAL', name: 'Legal'},
        {id: 'LEDGER', name: 'Ledger'},
    ];

    const EDITOR_FRAME = 'iframe.polarion-dle-RichTextArea';
    const PAGE_BREAK = '.polarion-dle-pageBreak';
    const CONTEXT_POPUP = 'polarion-dle-TypeIconContextPopup';
    const SUBMENU_POPUP = 'gwt-MenuBarPopup';
    const MENU_ITEM = 'td[role="menuitem"]';
    const SELECTED = 'polarion-MenuButton-selected';
    const SUBMENU_ICON_SELECTED = 'subMenuIcon-selected';
    const CHECKMARK = '/polarion/ria/images/bubble_panel/checkmark.png';

    const ROW_ID = 'pdf-exporter-paper-size';
    const MENU_ID = 'pdf-exporter-paper-size-menu';

    const watchedDocuments = new WeakSet();
    let pressedPageBreak = null; // the page break the last mousedown in the editor was on, if it was on one
    let available = false; // whether the server keeps the paper size of a page break

    /** The paper size of the page break, or null for the one of the export. */
    function paperSizeOf(pageBreak) {
        const size = pageBreak.getAttribute(PAPER_SIZE);
        return PAPER_SIZES.some(known => known.id === size) ? size : null;
    }

    function dispatchMouse(type, element) {
        element.dispatchEvent(new MouseEvent(type, {bubbles: true, cancelable: true}));
    }

    /** Polarion's own submenu (of Insert or Orientation) which is open, if one is. */
    function openSubmenu() {
        return Array.from(document.getElementsByClassName(SUBMENU_POPUP)).find(popup => popup.id !== MENU_ID) || null;
    }

    function isDisabled(item) {
        return /disabled/i.test(item.className);
    }

    function editorDocumentOf(frame) {
        try {
            return frame.contentDocument;
        } catch (e) {
            return null; // not the editor of this origin
        }
    }

    function watchEditor(frame) {
        const editorDocument = editorDocumentOf(frame);
        if (!editorDocument || watchedDocuments.has(editorDocument)) {
            return;
        }
        watchedDocuments.add(editorDocument);
        editorDocument.addEventListener('mousedown', function (event) {
            const target = event.target;
            pressedPageBreak = target && typeof target.closest === 'function' ? target.closest(PAGE_BREAK) : null;
        }, true);
    }

    function watchEditors() {
        document.querySelectorAll(EDITOR_FRAME).forEach(watchEditor);
    }

    /**
     * The rows of Polarion's submenus, with its look: the frame of a GWT menu popup around a menu bar, an item
     * with a checkmark for the paper size the page break has and an item without an icon for every other one.
     */
    function buildMenu(current, choose) {
        const menu = document.createElement('div');
        menu.id = MENU_ID;
        menu.className = SUBMENU_POPUP + ' polarion-MenuButton-MenuPopup';
        menu.style.position = 'absolute';
        menu.style.overflow = 'visible';
        menu.style.zIndex = '110';
        // Positioned in the narrow popup of the menu, which would otherwise fold a checkmark and its label apart
        menu.style.whiteSpace = 'nowrap';
        menu.innerHTML = '<div><table cellspacing="0" cellpadding="0"><tbody>'
            + '<tr class="menuPopupTop"><td class="menuPopupTopLeft"><div class="menuPopupTopLeftInner"></div></td>'
            + '<td class="menuPopupTopCenter"><div class="menuPopupTopCenterInner"></div></td>'
            + '<td class="menuPopupTopRight"><div class="menuPopupTopRightInner"></div></td></tr>'
            + '<tr class="menuPopupMiddle"><td class="menuPopupMiddleLeft"><div class="menuPopupMiddleLeftInner"></div></td>'
            + '<td class="menuPopupMiddleCenter"><div class="menuPopupMiddleCenterInner menuPopupContent">'
            + '<div role="menubar" class="polarion-MenuButton-Menu polarion-MenuButton-Menu-vertical"><table><tbody></tbody></table></div>'
            + '</div></td>'
            + '<td class="menuPopupMiddleRight"><div class="menuPopupMiddleRightInner"></div></td></tr>'
            + '<tr class="menuPopupBottom"><td class="menuPopupBottomLeft"><div class="menuPopupBottomLeftInner"></div></td>'
            + '<td class="menuPopupBottomCenter"><div class="menuPopupBottomCenterInner"></div></td>'
            + '<td class="menuPopupBottomRight"><div class="menuPopupBottomRightInner"></div></td></tr>'
            + '</tbody></table></div>';

        const rows = menu.querySelector('[role="menubar"] tbody');
        const choices = [{id: null, name: 'Default', title: 'Print the section above on the paper size of the export'}]
            .concat(PAPER_SIZES.map(size => ({id: size.id, name: size.name, title: 'Print the section above on ' + size.name + ' paper'})));
        choices.forEach(function (choice) {
            const checked = choice.id === current;
            const item = document.createElement('td');
            item.className = 'polarion-MenuButton ' + (checked ? 'polarion-MenuButton-MenuItemWithIcon' : 'polarion-MenuButton-noIcon');
            item.setAttribute('role', 'menuitem');
            item.setAttribute('colspan', '2');
            item.title = choice.title;
            item.dataset.paperSize = choice.id || '';
            if (checked) {
                const icon = document.createElement('img');
                icon.className = 'polarion-MenuButton-Icon';
                icon.src = CHECKMARK;
                item.appendChild(icon);
            }
            const label = document.createElement('span');
            label.className = 'polarion-MenuButton-Label';
            label.textContent = choice.name;
            item.appendChild(label);
            item.addEventListener('mouseover', () => item.classList.add(SELECTED));
            item.addEventListener('mouseout', () => item.classList.remove(SELECTED));
            item.addEventListener('click', function (event) {
                event.stopPropagation();
                choose(choice.id);
            });
            const row = document.createElement('tr');
            row.appendChild(item);
            rows.appendChild(row);
        });
        return menu;
    }

    /**
     * Adds the Paper Size row under Orientation, as a copy of Orientation's own row, so that it looks the same
     * whatever Polarion's theme does with it.
     */
    function extend(popup) {
        const pageBreak = pressedPageBreak;
        const rows = popup.querySelector('[role="menubar"] > table > tbody');
        if (!available || !pageBreak || !pageBreak.isConnected || !rows) {
            return; // not the menu of a page break, or of one whose paper size the server would drop
        }
        const previous = rows.querySelector('#' + ROW_ID);
        if (previous) {
            previous.closest('tr').remove();
        }
        // Delete, Insert, Orientation: the last item with a submenu is Orientation, and Delete has none
        const items = Array.from(rows.querySelectorAll(':scope > tr > ' + MENU_ITEM));
        const orientation = items.filter(item => item.getAttribute('aria-haspopup') === 'true').pop();
        const plainItem = items.find(item => item.getAttribute('aria-haspopup') !== 'true');
        if (!orientation || !plainItem) {
            return;
        }

        const row = orientation.closest('tr').cloneNode(true);
        const item = row.querySelector(MENU_ITEM);
        item.id = ROW_ID;
        item.classList.remove(SELECTED);
        item.removeAttribute('title');
        item.querySelector('.polarion-MenuButton-Label').textContent = 'Paper Size';
        row.querySelectorAll('.' + SUBMENU_ICON_SELECTED).forEach(cell => cell.classList.remove(SUBMENU_ICON_SELECTED));
        rows.appendChild(row);
        if (isDisabled(orientation)) {
            return; // a page break which cannot be turned cannot be resized either
        }

        const menuBar = rows.closest('[role="menubar"]');
        const closeMenu = function () {
            const menu = popup.querySelector('#' + MENU_ID);
            if (menu) {
                menu.remove();
            }
            item.classList.remove(SELECTED);
            row.querySelectorAll('.subMenuIcon').forEach(cell => cell.classList.remove(SUBMENU_ICON_SELECTED));
        };

        const choose = function (size) {
            closeMenu();
            // Polarion's own command for the orientation the page break already has (Portrait, then Landscape, in
            // its submenu): it is what there is to save and to undo. Undo goes back to the page break as it is when
            // the command starts, so the paper size is set once it is done.
            dispatchMouse('mouseover', orientation);
            const submenu = openSubmenu();
            const choices = submenu ? submenu.querySelectorAll(MENU_ITEM) : [];
            const current = choices.length === 2 ? choices[pageBreak.getAttribute('data-is-landscape') === 'true' ? 1 : 0] : null;
            if (current) {
                dispatchMouse('click', current);
                if (size) {
                    pageBreak.setAttribute(PAPER_SIZE, size);
                } else {
                    pageBreak.removeAttribute(PAPER_SIZE);
                }
            } else {
                console.error('pdf-exporter: the Orientation submenu of the page break was not found, its paper size is left as it was.');
            }
        };

        const openMenu = function () {
            if (popup.querySelector('#' + MENU_ID)) {
                return;
            }
            // Polarion's own submenu stays open over a row which is not one of its own, and hovering an item without
            // a submenu is what closes it; leaving that item again takes its highlight away
            if (openSubmenu()) {
                dispatchMouse('mouseover', plainItem);
                dispatchMouse('mouseout', plainItem);
            }
            item.classList.add(SELECTED);
            row.querySelectorAll('.subMenuIcon').forEach(cell => cell.classList.add(SUBMENU_ICON_SELECTED));

            const menu = buildMenu(paperSizeOf(pageBreak), choose);
            // Inside the popup, not beside it: a mousedown outside its popup is what makes Polarion close a menu
            popup.appendChild(menu);
            const popupBox = popup.getBoundingClientRect();
            const rowBox = row.getBoundingClientRect();
            menu.style.left = (rowBox.right - popupBox.left) + 'px';
            // Beside its row, or as far above it as it takes to be in the window as a whole
            const menuBox = menu.getBoundingClientRect();
            const outside = Math.max(0, rowBox.top + menuBox.height - window.innerHeight);
            menu.style.top = (rowBox.top - popupBox.top - Math.min(outside, rowBox.top)) + 'px';
        };

        item.addEventListener('mouseover', openMenu);
        menuBar.addEventListener('mouseover', function (event) {
            if (!row.contains(event.target)) {
                closeMenu();
            }
        });
    }

    function checkAvailable() {
        fetch(AVAILABLE_URL)
            .then(response => response.ok ? response.json() : Promise.reject(new Error('HTTP ' + response.status)))
            .then(function (kept) {
                available = kept === true;
                if (!available) {
                    console.warn('pdf-exporter: Polarion does not keep the paper size of page breaks, its menu is not offered. Restart Polarion, and see the server log if that does not help.');
                }
            })
            .catch(error => console.error('pdf-exporter: cannot tell whether Polarion keeps the paper size of page breaks, its menu is not offered.', error));
    }

    function start() {
        checkAvailable();

        // The editor's iframe comes and goes with the document open in it, and the pointer goes over it before
        // any page break in it can be clicked
        document.addEventListener('mouseover', function (event) {
            if (event.target instanceof HTMLIFrameElement && event.target.matches(EDITOR_FRAME)) {
                watchEditor(event.target);
            }
        }, true);
        watchEditors();

        new MutationObserver(function (mutations) {
            mutations.forEach(function (mutation) {
                mutation.addedNodes.forEach(function (node) {
                    if (node.nodeType === Node.ELEMENT_NODE && node.classList.contains(CONTEXT_POPUP)) {
                        watchEditors();
                        extend(node);
                    }
                });
            });
        }).observe(document.body, {childList: true});
    }

    window.pdfExporterPageBreakPaperSize = true;

    if (document.body) {
        start();
    } else {
        document.addEventListener('DOMContentLoaded', start);
    }
})();
