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
 * Where the paper size is kept: Polarion writes a page break back with its id, its orientation and its
 * class and nothing else, so an attribute of its own would be gone with the next save. The id is a wiki
 * macro id, though - "polarion_wiki macro name=page_break;params=uid=1" - and Polarion keeps every
 * parameter of it, a copied page break included (that gets a new uid and keeps the rest). So the paper
 * size is a parameter there, pdfPaperSize=A3, and CustomPageBreakPart reads it on export.
 *
 * The id is written right before a save only, though. Until then the paper size chosen is in an attribute of
 * the page break, because undo finds the page break by the id it had when it was changed: with another one it
 * is not found, and undo inserts it a second time. What undo puts back is the whole element as it was before a
 * command. So a paper size is chosen with a command of Polarion's own - the orientation the page break already
 * has, picked in the Orientation submenu, which marks the page break changed whether or not it changes - and the
 * attribute is set when that is done. Undo then takes the paper size back, and redo sets it again.
 *
 * Why a save numbers all page breaks together: Polarion takes a page break whose id changed for a new one, and
 * gives a new one the first uid from 1 on which makes an id no other part of the document has. It compares the
 * whole id, so with a paper size in it uid=1 is free again although there is a page break with uid=1 - and the
 * parts of a document in Polarion's REST API are known by the uid alone: it refuses to write a document with two
 * page breaks of one uid. Within one save the numbers only ever go up, though. So when a save is about to number
 * any page break of a document which has paper sizes, all of them are made new ones first.
 *
 * Loaded by toolbar-injector.js into the main Polarion page, where Polarion draws the menu. It runs there once and
 * outlasts the documents opened, while the editor's iframe is made anew for every one of them.
 */
(function () {
    'use strict';

    if (window.pdfExporterPageBreakPaperSize) {
        return; // loaded again, by another run of toolbar-injector.js
    }

    const MACRO = 'polarion_wiki macro name=page_break';
    const PARAMETERS = ';params=';
    const PAPER_SIZE = 'pdfPaperSize';
    const UID = 'uid';
    const CHOSEN = 'data-pdf-paper-size'; // the paper size chosen since the last save, empty for the one of the export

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
    const COMMENT_FRAME = 'iframe.polarion-rte-RichTextArea'; // its Save shortcut saves the document as well
    const PAGE_BREAK = '.polarion-dle-pageBreak';
    const CONTEXT_POPUP = 'polarion-dle-TypeIconContextPopup';
    const SUBMENU_POPUP = 'gwt-MenuBarPopup';
    const MENU_ITEM = 'td[role="menuitem"]';
    const SELECTED = 'polarion-MenuButton-selected';
    const SUBMENU_ICON_SELECTED = 'subMenuIcon-selected';
    const CHECKMARK = '/polarion/ria/images/bubble_panel/checkmark.png';
    const TOOLBAR_BUTTON = '.polarion-dle-toolbar-Button';
    const SAVE_ICON = 'img[src*="/polarion/ria/images/dle/save.png"]';
    const KEY_CODE_S = 83; // what Polarion compares for its Save shortcut, whatever the keyboard layout is

    const ROW_ID = 'pdf-exporter-paper-size';
    const MENU_ID = 'pdf-exporter-paper-size-menu';

    const watchedDocuments = new WeakSet();
    let pressedPageBreak = null; // the page break the last mousedown in the editor was on, if it was on one
    let madeNew = []; // the page breaks made new ones for a save, with the ids they had before it
    let newPageBreaks = 0;

    function parametersOf(id) {
        const start = id.indexOf(PARAMETERS);
        return start < 0 ? [] : id.substring(start + PARAMETERS.length).split('|').filter(parameter => parameter);
    }

    function parameterOf(id, name) {
        const parameter = parametersOf(id).find(candidate => candidate.startsWith(name + '='));
        return parameter ? parameter.substring(name.length + 1) : null;
    }

    function withParameters(id, parameters) {
        const start = id.indexOf(PARAMETERS);
        const macro = start < 0 ? id : id.substring(0, start);
        return parameters.length ? macro + PARAMETERS + parameters.join('|') : macro;
    }

    /** The paper size a page break's id names, or null when it names none. */
    function paperSizeOf(id) {
        const size = parameterOf(id || '', PAPER_SIZE);
        return PAPER_SIZES.some(known => known.id === size) ? size : null;
    }

    /** The id with the paper size set, or removed when the size is null. Every other parameter stays as it is. */
    function withPaperSize(id, size) {
        const others = parametersOf(id).filter(parameter => !parameter.startsWith(PAPER_SIZE + '='));
        return withParameters(id, size ? others.concat(PAPER_SIZE + '=' + size) : others);
    }

    /**
     * The id with a uid no saved page break has, which is one for the next save to replace: Polarion saves numbers
     * only, and calls what it has not saved yet "client1" and so on itself.
     */
    function withNewUid(id) {
        newPageBreaks++;
        const others = parametersOf(id).filter(parameter => !parameter.startsWith(UID + '='));
        return withParameters(id, [UID + '=paperSize' + newPageBreaks].concat(others));
    }

    /** The paper size the page break has in the editor, saved or not, or null for the one of the export. */
    function currentPaperSizeOf(pageBreak) {
        const chosen = pageBreak.getAttribute(CHOSEN);
        return chosen === null ? paperSizeOf(pageBreak.id) : chosen || null;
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

    /**
     * Writes the paper sizes chosen into the ids. When the save about to start would number any page break then,
     * every page break of the document is made a new one.
     */
    function writeIds(editorDocument) {
        const pageBreaks = Array.from(editorDocument.querySelectorAll(PAGE_BREAK))
            .filter(pageBreak => pageBreak.id.startsWith(MACRO));
        const uids = pageBreaks.map(pageBreak => parameterOf(pageBreak.id, UID));
        const anyNew = uids.some(uid => !/^\d+$/.test(uid || ''));
        const anyTwice = new Set(uids).size < uids.length; // saved by an editor without this script
        const anyChosen = pageBreaks.some(pageBreak => currentPaperSizeOf(pageBreak) !== paperSizeOf(pageBreak.id));
        if (anyChosen || ((anyNew || anyTwice) && pageBreaks.some(currentPaperSizeOf))) {
            pageBreaks.forEach(function (pageBreak) {
                const savedId = pageBreak.id;
                pageBreak.id = withNewUid(pageBreak.hasAttribute(CHOSEN)
                    ? withPaperSize(savedId, currentPaperSizeOf(pageBreak)) : savedId);
                madeNew.push({pageBreak: pageBreak, savedId: savedId, newId: pageBreak.id});
            });
        }
    }

    function beforeSave() {
        takeBack();
        document.querySelectorAll(EDITOR_FRAME).forEach(function (frame) {
            const editorDocument = editorDocumentOf(frame);
            if (editorDocument) {
                writeIds(editorDocument);
            }
        });
    }

    /**
     * Gives the page breaks the ids they had before a save which did not take place - a property which is not
     * valid, say. A save which did has drawn the document anew, and these page breaks are not in it any more.
     */
    function takeBack() {
        madeNew.forEach(function (made) {
            if (made.pageBreak.isConnected && made.pageBreak.id === made.newId) {
                made.pageBreak.id = made.savedId;
            }
        });
        madeNew = [];
    }

    function isSaveShortcut(event) {
        return (event.ctrlKey || event.metaKey) && !event.altKey && !event.shiftKey && event.keyCode === KEY_CODE_S;
    }

    function watchEditor(frame) {
        const editorDocument = editorDocumentOf(frame);
        if (!editorDocument || watchedDocuments.has(editorDocument)) {
            return;
        }
        watchedDocuments.add(editorDocument);
        const editorWindow = editorDocument.defaultView;
        editorWindow.addEventListener('mousedown', takeBack, true);
        editorWindow.addEventListener('keydown', function (event) {
            takeBack();
            if (isSaveShortcut(event)) {
                beforeSave();
            }
        }, true);
        editorWindow.addEventListener('blur', watchFocused);
        // Polarion listens to the keys at the very same place, and saves (or undoes) right there. What listens at one
        // place is called in the order it was added, so Polarion's listener - GWT keeps it at the frame - goes behind.
        if (typeof frame.__gwt_handler === 'function') {
            editorWindow.removeEventListener('keydown', frame.__gwt_handler, true);
            editorWindow.addEventListener('keydown', frame.__gwt_handler, true);
        }
        editorDocument.addEventListener('mousedown', function (event) {
            const target = event.target;
            pressedPageBreak = target && typeof target.closest === 'function' ? target.closest(PAGE_BREAK) : null;
        }, true);
    }

    function watchEditors() {
        document.querySelectorAll(EDITOR_FRAME + ',' + COMMENT_FRAME).forEach(watchEditor);
    }

    /** The editor of a comment has the focus as soon as it opens, without the pointer going over it. */
    function watchFocused() {
        setTimeout(watchEditors, 0);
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
        if (!pageBreak || !pageBreak.isConnected || !rows) {
            return; // not the menu of a page break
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
                pageBreak.setAttribute(CHOSEN, size || '');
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

            const menu = buildMenu(currentPaperSizeOf(pageBreak), choose);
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

    function toolbarButtonOf(event) {
        return event.target && typeof event.target.closest === 'function' ? event.target.closest(TOOLBAR_BUTTON) : null;
    }

    function start() {
        // The editor's iframe comes and goes with the document open in it, and the pointer goes over it before
        // any page break in it can be clicked
        document.addEventListener('mouseover', function (event) {
            if (event.target instanceof HTMLIFrameElement && event.target.matches(EDITOR_FRAME + ',' + COMMENT_FRAME)) {
                watchEditor(event.target);
            }
        }, true);
        window.addEventListener('blur', watchFocused);
        watchEditors();

        // What saves a document: the button of the editor's toolbar, and the shortcut in the editor, in the editor of a
        // comment and in the main page. Polarion collects what it saves while it handles them, so this has to come first.
        window.addEventListener('mousedown', function (event) {
            if (toolbarButtonOf(event)) {
                takeBack(); // Undo is one of these
            }
        }, true);
        window.addEventListener('click', function (event) {
            const button = toolbarButtonOf(event);
            if (button && button.querySelector(SAVE_ICON)) {
                beforeSave();
            }
        }, true);
        window.addEventListener('keydown', function (event) {
            if (isSaveShortcut(event)) {
                beforeSave();
            }
        }, true);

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

    window.pdfExporterPageBreakPaperSize = {paperSizeOf: paperSizeOf, withPaperSize: withPaperSize};

    if (document.body) {
        start();
    } else {
        document.addEventListener('DOMContentLoaded', start);
    }
})();
