#!/usr/bin/env python3
"""A local stand-in for the ControlResell public API, for the native smoke tests. Loopback HTTP only.

Usage: python3 scripts/fake-api.py --port PORT --key API_KEY --log FILE
       python3 scripts/fake-api.py --dump   (print every payload it serves as one JSON object and exit; the JVM test
                                             SmokeFakeApiContractTest decodes them with the pinned Kotlin SDK models)
Every request is appended to the log as one JSON line (method, path, query, headers).
"""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

PREFIX = '/api/public/v1'
ME = {'id': 42, 'username': 'smoke-seller', 'currency': 'EUR'}
ACCOUNTS = [{'id': f'acc_{n}', 'platform': 'vinted', 'name': f'Account {n}', 'status': 'CONNECTED'} for n in range(1, 4)]
# The nested lists are not empty so that the types inside them (ItemPhoto, ItemEnumValue, ItemAttribute,
# ItemCustomField) are decoded by the contract test too.
ITEMS = [{'id': n, 'name': f'Item {n}', 'photos': [{'id': f'photo_{n}', 'index': 0, 'url': f'https://example.com/photos/{n}.jpg'}],
          'colorIds': [1], 'labels': ['smoke'], 'sold': n % 2 == 0,
          'materialIds': [2], 'enumValues': [{'enumKey': 'season', 'enumValue': 'SUMMER'}],
          'attributes': [{'fieldKey': 'brand_note', 'value': 'vintage'}], 'customFields': [{'fieldId': 7, 'value': 'shelf A'}],
          'createdAt': '2026-10-01T10:00:00Z', 'updatedAt': '2026-10-02T10:00:00Z',
          'sellingPrice': {'amount': f'{n}.50', 'currency': 'EUR'}} for n in range(1, 6)]
LISTINGS = [{'id': 'lst_1', 'itemId': 1, 'accountId': 'acc_1', 'platformId': '9001', 'url': 'https://example.com/items/9001',
             'price': {'amount': '1.50', 'currency': 'EUR'}, 'status': 'ONLINE',
             'publishedAt': '2026-10-01T11:00:00Z', 'updatedAt': '2026-10-01T11:00:00Z'}]
CONVERSATIONS = [{'id': f'conv_{n}', 'accountId': 'acc_1', 'unread': n == 1, 'pinned': False, 'aiEnabled': n == 2,
                  'updatedAt': '2026-10-03T09:00:00Z', 'buyerLogin': f'buyer{n}'} for n in range(1, 3)]
MESSAGES = [{'id': f'msg_{n}', 'conversationId': 'conv_1', 'author': 'BUYER', 'type': 'MESSAGE', 'status': 'SENT',
             'createdAt': '2026-10-03T09:00:00Z', 'body': f'Hello {n}'} for n in range(1, 4)]
ACTIVITY = [{'id': f'evt_{n}', 'kind': 'PUBLICATION', 'status': 'DONE', 'at': '2026-10-03T09:00:00Z', 'accountId': 'acc_1',
             'item': {'id': n, 'title': f'Item {n}', 'price': {'amount': f'{n}.50', 'currency': 'EUR'}}} for n in range(1, 4)]
AI_PHOTO = {'id': 'aip_1', 'itemId': 1, 'sourceFileId': 'file_1', 'type': 'CUTOUT', 'credits': 2, 'status': 'DELIVERED',
            'aiGenerated': True, 'conditionChecked': True, 'createdAt': '2026-10-03T09:00:00Z',
            'photo': {'id': 'file_2', 'url': 'https://example.com/photos/ai.jpg', 'createdAt': '2026-10-03T09:01:00Z', 'status': 'CONFIRMED'}}
AI_PHOTOS = [AI_PHOTO, dict(AI_PHOTO, id='aip_2', type='WORN', status='SENT', photo=None)]
AI_PHOTO_OFFER = {'types': [{'type': 'CUTOUT', 'credits': 2, 'aiGenerated': True, 'worn': False, 'available': True}], 'consentGiven': True}
BACKGROUNDS = [{'id': 'bg_1', 'name': 'Wooden floor', 'imageUrl': 'https://example.com/backgrounds/1.jpg', 'category': 'floor'}]
CLOSET_PROMOTION = {'accountId': 'acc_1', 'active': False, 'auto': True, 'autoAllowed': True, 'pending': False, 'canBuy': True,
                    'history': [{'source': 'AUTO', 'status': 'ENDED', 'requestedAt': '2026-09-01T10:00:00Z',
                                 'paidPrice': {'amount': '3.00', 'currency': 'EUR'}, 'discountPercent': 10}]}
CONVERSATION_ITEMS = [{'id': 1, 'name': 'Item 1', 'sold': False, 'transactionIds': ['tr_1'], 'price': {'amount': '1.50', 'currency': 'EUR'}}]
SHIPPING_EXTENSION = {'state': 'AVAILABLE', 'orderId': 'ord_1'}
GOALS = {'monthlyRevenue': {'amount': '2500.00', 'currency': 'EUR'}, 'dailyPublications': 20, 'updatedAt': '2026-10-01T10:00:00Z'}
AI_ANALYSIS_SETTINGS = {'instructions': 'Short titles.', 'examplesSource': 'ITEMS', 'titleExamples': [], 'descriptionExamples': [],
                        'leboncoinShortDescription': False}
ITEM_ANALYSIS = {'itemId': 1, 'status': 'COMPLETED', 'analysisId': 'ana_1'}
ITEM_HISTORY = [{'id': f'his_{n}', 'itemId': 1, 'type': 'PUBLISH', 'createdAt': '2026-10-01T11:00:00Z', 'accountId': 'acc_1',
                 'platform': 'VINTED'} for n in range(1, 4)]
PRICE_ESTIMATION = {'itemId': 1, 'estimation': {'listingPrice': {'amount': '12.00', 'currency': 'EUR'}, 'netPrice': {'amount': '11.00', 'currency': 'EUR'},
                                               'fromModel': True, 'evaluatedPrice': {'amount': '12.50', 'currency': 'EUR'},
                                               'priceRange': {'min': {'amount': '10.00', 'currency': 'EUR'}, 'max': {'amount': '15.00', 'currency': 'EUR'}},
                                               'saleProbability30d': 0.62}}
NOTIFICATION_SETTINGS = {'switches': {'SOLD_ITEM': True, 'NEW_MESSAGE': False}, 'dailyRecapHour': 0, 'accountIds': None}
LABEL_SETTINGS = {'disableAutomaticLabelCreation': False, 'dropOffType': 'MAILBOX', 'titleType': 'ITEM_NAME'}
SAVED_FILTERS = [{'id': 'flt_1', 'criteria': {'platforms': ['VINTED'], 'estimatedPrice': {'min': {'amount': '5.00', 'currency': 'EUR'}}}}]
SUBSCRIPTION = {'state': 'ACTIVE', 'currentPeriodEnd': '2026-11-01T00:00:00Z', 'billingInterval': 'MONTH',
                'renewalAmount': {'amount': '29.00', 'currency': 'EUR'}, 'plans': [{'id': 1, 'name': 'Business', 'quantity': 1}],
                'limits': [{'name': 'AI_LISTINGS', 'used': 3, 'included': 100, 'period': 'MONTH'}],
                'features': [{'name': 'AUTOMATIC_MESSAGES', 'included': True}]}


def error(status, code, message):
    return status, {'error': {'code': code, 'message': message, 'params': {}, 'requestId': 'req_smoke'}}


def page(elements, query):
    limit = int(query.get('limit', ['50'])[0])
    start = int(query.get('cursor', ['0'])[0])
    chunk = elements[start:start + limit]
    following = start + limit
    return 200, {'data': chunk, 'nextCursor': str(following) if following < len(elements) else None}


def route(path, query):
    """The answer (status, body) to an authenticated GET; shared by the server and by --dump."""
    if not path.startswith(PREFIX):
        return error(404, 'route_not_found', 'No such route.')
    path = path[len(PREFIX):]
    if path == '/me':
        return 200, ME
    if path == '/accounts':
        return page(ACCOUNTS, query)
    if path.endswith('/closet-promotion'):
        return 200, CLOSET_PROMOTION
    if path == '/activity':
        return page(ACTIVITY, query)
    if path == '/ai-photos':
        return page(AI_PHOTOS, query)
    if path == '/ai-photos/offer':
        return 200, AI_PHOTO_OFFER
    if path == '/ai-photos/republication-backgrounds':
        return page(BACKGROUNDS, query)
    if path.startswith('/ai-photos/'):
        found = [p for p in AI_PHOTOS if p['id'] == path.split('/')[2]]
        return (200, found[0]) if found else error(404, 'ai_photo_not_found', 'No such AI photo.')
    if path == '/goals':
        return 200, GOALS
    if path == '/notifications/settings':
        return 200, NOTIFICATION_SETTINGS
    if path == '/orders/label-settings':
        return 200, LABEL_SETTINGS
    if path == '/saved-filters':
        return page(SAVED_FILTERS, query)
    if path == '/subscription':
        return 200, SUBSCRIPTION
    if path == '/items/ai-analysis-settings':
        return 200, AI_ANALYSIS_SETTINGS
    if path.endswith('/analysis'):
        return 200, ITEM_ANALYSIS
    if path.endswith('/history'):
        return page(ITEM_HISTORY, query)
    if path.endswith('/price-estimation'):
        return 200, PRICE_ESTIMATION
    if path.endswith('/shipping-extension'):
        return 200, SHIPPING_EXTENSION
    if path.startswith('/conversations/') and path.endswith('/items'):
        return 200, {'data': CONVERSATION_ITEMS, 'nextCursor': None}
    if path.startswith('/accounts/'):
        found = [a for a in ACCOUNTS if a['id'] == path.split('/')[2]]
        return (200, found[0]) if found else error(404, 'account_not_found', 'No such account.')
    if path == '/items':
        selected = ITEMS
        if 'sold' in query:
            selected = [i for i in selected if str(i['sold']).lower() == query['sold'][0]]
        return page(selected, query)
    if path == '/items/429':
        return error(429, 'rate_limited', 'Too many requests.')
    if path == '/items/402':
        return error(402, 'plan_required', 'Your plan does not include the API.')
    if path.endswith('/listings'):
        return 200, {'data': LISTINGS, 'nextCursor': None}
    if path.startswith('/items/'):
        found = [i for i in ITEMS if str(i['id']) == path.split('/')[2]]
        return (200, found[0]) if found else error(404, 'item_not_found', 'No such item.')
    if path == '/conversations':
        return page(CONVERSATIONS, query)
    if path.endswith('/messages'):
        return page(MESSAGES, query)
    if path.startswith('/conversations/'):
        found = [c for c in CONVERSATIONS if c['id'] == path.split('/')[2]]
        return (200, found[0]) if found else error(404, 'conversation_not_found', 'No such conversation.')
    return error(404, 'route_not_found', 'No such route.')


def snapshot():
    """Every payload the smoke reads, by name, taken from route() itself so the dump cannot drift from the server."""
    def get(path):
        status, body = route(PREFIX + path, {})
        assert status == 200, (path, status)
        return body
    return {
        'me': get('/me'),
        'accountPage': get('/accounts'),
        'account': get('/accounts/acc_1'),
        'itemPage': get('/items'),
        'item': get('/items/1'),
        'listingPage': get('/items/1/listings'),
        'conversationPage': get('/conversations'),
        'conversation': get('/conversations/conv_1'),
        'messagePage': get('/conversations/conv_1/messages'),
        'activityPage': get('/activity'),
        'aiPhotoPage': get('/ai-photos'),
        'aiPhoto': get('/ai-photos/aip_1'),
        'aiPhotoOffer': get('/ai-photos/offer'),
        'backgroundPage': get('/ai-photos/republication-backgrounds'),
        'closetPromotion': get('/accounts/acc_1/closet-promotion'),
        'conversationItemPage': get('/conversations/conv_1/items'),
        'shippingExtension': get('/conversations/conv_1/shipping-extension'),
        'goals': get('/goals'),
        'aiAnalysisSettings': get('/items/ai-analysis-settings'),
        'itemAnalysis': get('/items/1/analysis'),
        'itemHistoryPage': get('/items/1/history'),
        'priceEstimation': get('/items/1/price-estimation'),
        'notificationSettings': get('/notifications/settings'),
        'labelSettings': get('/orders/label-settings'),
        'savedFilterPage': get('/saved-filters'),
        'subscription': get('/subscription'),
        'errors': [route(PREFIX + path, {})[1] for path in ('/items/999', '/items/402', '/items/429', '/nowhere')]
                  + [error(401, 'invalid_token', 'The API key is invalid or revoked.')[1]],
    }


def handler(key, log):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_GET(self):
            url = urlsplit(self.path)
            query = parse_qs(url.query)
            with open(log, 'a') as output:
                output.write(json.dumps({'method': 'GET', 'path': url.path, 'query': query, 'headers': dict(self.headers)}) + '\n')
            if self.headers.get('Authorization') != f'Bearer {key}':
                status, body = error(401, 'invalid_token', 'The API key is invalid or revoked.')
            else:
                status, body = route(url.path, query)
            payload = json.dumps(body).encode()
            self.send_response(status)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(payload)))
            if status == 429:
                self.send_header('Retry-After', '7')
            self.end_headers()
            self.wfile.write(payload)
    return Handler


def main():
    args = argparse.ArgumentParser()
    args.add_argument('--dump', action='store_true')
    args.add_argument('--port', type=int)
    args.add_argument('--key')
    args.add_argument('--log')
    options = args.parse_args()
    if options.dump:
        if options.port is not None or options.key or options.log:
            args.error('--dump takes no other option.')
        print(json.dumps(snapshot()))
        return
    if options.port is None or not options.key or not options.log:
        args.error('--port, --key and --log are required unless --dump is given.')
    ThreadingHTTPServer(('127.0.0.1', options.port), handler(options.key, options.log)).serve_forever()


if __name__ == '__main__':
    main()
